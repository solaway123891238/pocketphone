package com.pocketphone;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Call {
	public enum State { IDLE, CALLING, RINGING, TALKING }

	private static final AudioFormat FORMAT = new AudioFormat(Voice.RATE, 16, 1, true, false);
	// What older phones use, and microphones that cannot do better.
	private static final AudioFormat PLAIN = new AudioFormat(16000, 16, 1, true, false);
	private static final AudioFormat MIDDLE = new AudioFormat(24000, 16, 1, true, false);
	// People in this call whose phones understand full quality.
	private static final java.util.Set<String> FULL = new java.util.HashSet<>();
	private static final java.util.Map<String, Voice.Encoder> ENCODERS = new java.util.HashMap<>();
	// People whose phones understand Opus, and what unpacks each of their voices.
	private static final java.util.Set<String> OPUS = new java.util.HashSet<>();
	private static final java.util.Map<String, Voice.OpusIn> DECODERS = new java.util.HashMap<>();
	private static volatile boolean opusWanted;
	// Phones that can take the soundboard apart from the voice, and what plays it.
	private static final java.util.Set<String> SPLIT = new java.util.HashSet<>();
	private static final java.util.Map<String, Voice.OpusIn> BOARD_DECODERS = new java.util.HashMap<>();
	private static final java.util.Map<String, Playback> BOARDS = new java.util.HashMap<>();
	public static State state = State.IDLE;
	public static String peer = "";
	public static boolean video;
	public static volatile boolean muted;
	public static boolean speakerOff, cameraOff;
	// A pretend call to yourself, to try the FaceTime screen alone.
	public static boolean demo;
	public static long startedAt;
	private static volatile TargetDataLine mic;

	// Group calls: everyone invited, and those who have actually joined.
	static final java.util.Set<String> MEMBERS = new java.util.LinkedHashSet<>(), PARTY = new java.util.LinkedHashSet<>();
	static final java.util.Map<String, java.awt.image.BufferedImage> FACES = new java.util.HashMap<>();
	private static final java.util.Map<String, Playback> VOICES = new java.util.HashMap<>();
	private static String groupId = "";

	// Group calls you were asked to, or left, that may still be going on.
	private record Live(boolean video, long since) {}
	private static final java.util.Map<String, Live> LIVE = new java.util.HashMap<>();
	private static boolean joining;

	static boolean live(String chat) {
		Live call = LIVE.get(chat);
		return call != null && System.currentTimeMillis() - call.since() < 60 * 60_000L;
	}

	// Asks whoever is still in the group's call to let you in. Nobody's phone rings.
	static void join(Messages.Chat chat) {
		if (state != State.IDLE || chat == null) return;
		var here = chat.members.stream().filter(n -> !n.equalsIgnoreCase(Messages.me()) && Phone.online(n) && reachable(n)).toList();
		Live call = LIVE.get(chat.id);
		if (here.isEmpty() || call == null) {
			LIVE.remove(chat.id);
			tell("That call has ended");
			return;
		}
		groupId = chat.id;
		MEMBERS.addAll(here);
		peer = chat.name;
		video = call.video();
		joining = true;
		dialledAt = System.currentTimeMillis();
		state = State.CALLING;
		recent(peer, "outgoing");
		for (String n : here) send(n, Packet.ACCEPT, invite());
	}

	// Someone came into the group call you are in, or are starting.
	private static void letIn(String from) {
		var chat = Messages.get(groupId);
		String name = MEMBERS.stream().filter(from::equalsIgnoreCase).findFirst().orElse(null);
		if (name == null && chat != null && chat.members.stream().anyMatch(from::equalsIgnoreCase)) name = from;
		if (name == null || state == State.RINGING) return;
		MEMBERS.add(name);
		if (state == State.CALLING) start();
		if (PARTY.add(name)) send(name, Packet.ACCEPT, new byte[0]);
	}

	static boolean group() {
		return !groupId.isEmpty();
	}

	// The conversation that belongs to the call.
	static String chatId() {
		return group() ? groupId : peer.toLowerCase();
	}

	private static byte[] invite() {
		var all = new java.util.ArrayList<>(MEMBERS);
		all.add(Messages.me());
		return (groupId + "\n" + String.join(",", all)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
	}

	static void dialGroup(Messages.Chat chat, boolean withVideo) {
		if (state != State.IDLE) return;
		if (live(chat.id)) {
			join(chat);
			return;
		}
		var here = chat.members.stream().filter(n -> !n.equalsIgnoreCase(Messages.me()) && Phone.online(n) && reachable(n)).toList();
		if (here.isEmpty()) {
			tell("Nobody in the group is online");
			return;
		}
		groupId = chat.id;
		MEMBERS.addAll(here);
		peer = chat.name;
		video = withVideo;
		dialledAt = System.currentTimeMillis();
		state = State.CALLING;
		recent(peer, "outgoing");
		for (String n : here) send(n, withVideo ? Packet.RING_VIDEO : Packet.RING, invite());
	}

	// True if the packet belongs to a group call.
	private static boolean groupPacket(Packet p) {
		String from = p.peer();
		boolean ring = p.kind() == Packet.RING || p.kind() == Packet.RING_VIDEO;
		if (ring && p.data().length > 0) {
			String[] part = new String(p.data(), java.nio.charset.StandardCharsets.UTF_8).split("\n");
			if (part.length != 2 || !part[0].matches("#[0-9a-f]{8}")) return true;
			var names = java.util.List.of(part[1].split(","));
			if (names.size() > 8 || names.stream().anyMatch(n -> !n.matches("[A-Za-z0-9_]{1,16}"))
					|| names.stream().noneMatch(from::equalsIgnoreCase) || names.stream().noneMatch(Messages.me()::equalsIgnoreCase)) return true;
			// They are calling the group you are already talking in: that joins them.
			if (state != State.IDLE && part[0].equals(groupId)) {
				letIn(from);
				return true;
			}
			LIVE.put(part[0], new Live(p.kind() == Packet.RING_VIDEO, System.currentTimeMillis()));
			if (Privacy.quiet || state != State.IDLE) {
				send(from, Packet.END, new byte[0]);
				return true;
			}
			groupId = part[0];
			names.stream().filter(n -> !n.equalsIgnoreCase(Messages.me())).forEach(MEMBERS::add);
			var chat = Messages.get(groupId);
			peer = chat == null ? from + "'s group" : chat.name;
			ringer = from;
			video = p.kind() == Packet.RING_VIDEO;
			state = State.RINGING;
			return true;
		}
		// A request to join carries the group's id.
		if (p.kind() == Packet.ACCEPT && p.data().length > 0) {
			String id = new String(p.data(), java.nio.charset.StandardCharsets.UTF_8).split("\n")[0];
			if (group() && id.equals(groupId)) letIn(from);
			return true;
		}
		if (!group()) return false;
		String name = MEMBERS.stream().filter(from::equalsIgnoreCase).findFirst().orElse(null);
		if (name == null) return true;
		if (p.kind() == Packet.ACCEPT) {
			if (state == State.CALLING) start();
			// Answer newcomers once, so they learn that we are here.
			if (state == State.TALKING && PARTY.add(name)) send(name, Packet.ACCEPT, new byte[0]);
		} else if (p.kind() == Packet.END) {
			if (state == State.RINGING) {
				if (name.equalsIgnoreCase(ringer)) {
					LIVE.remove(groupId);
					reset();
				}
			} else drop(name);
		} else if (state == State.TALKING && PARTY.contains(name)) {
			if (p.kind() == Packet.AUDIO) {
				listen(name, p.data());
			}
			else if (p.kind() == Packet.VIDEO && video) {
				if (p.data().length > 0) Video.show(name, p.data());
				else FACES.remove(name);
			}
		}
		return true;
	}

	private static String ringer = "";

	private static void drop(String name) {
		if (state == State.IDLE) return;
		MEMBERS.remove(name);
		boolean was = PARTY.remove(name);
		FACES.remove(name);
		for (var lines : java.util.List.of(VOICES, BOARDS)) {
			Playback line = lines.remove(name.toLowerCase());
			if (line != null) line.close();
		}
		if (MEMBERS.isEmpty() || was && PARTY.isEmpty()) {
			tell("Group call ended");
			hangUp();
		}
	}

	// Plays one packet of sound from someone, as loud as your settings say.
	private static void listen(String from, byte[] data) {
		String key = from.toLowerCase();
		if (data.length == 0) FULL.add(key);
		if (data.length == 1 && data[0] == 1) {
			OPUS.add(key);
			opusWanted = true;
		}
		if (data.length == 1 && data[0] == 2) SPLIT.add(key);
		if (data.length < 2 || speakerOff) return;
		boolean board = Voice.isBoard(data);
		byte[] sound = board ? BOARD_DECODERS.computeIfAbsent(key, k -> new Voice.OpusIn()).unpack(data)
				: Voice.isOpus(data) ? DECODERS.computeIfAbsent(key, k -> new Voice.OpusIn()).unpack(data) : Voice.unpack(data);
		if (sound == null) return;
		sound = Volume.apply(sound, Volume.gain(from, board ? Volume.BOARD : Volume.VOICE));
		try {
			var lines = board ? BOARDS : VOICES;
			Playback line = lines.get(key);
			if (line == null) {
				line = new Playback(FORMAT);
				lines.put(key, line);
			}
			line.add(sound);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	// Voice and soundboard as one, for phones that cannot take them apart.
	private static byte[] both(byte[] voice, byte[] board) {
		if (board == null) return voice;
		if (voice == null) return board;
		byte[] out = java.util.Arrays.copyOf(voice, board.length);
		for (int i = 0; i + 1 < out.length; i += 2) Voice.put(out, i, Voice.sample(out, i) + Voice.sample(board, i));
		return out;
	}

	// What the microphone thread made ready: either part may be missing.
	private record Sound(byte[] voice, byte[] board, byte[] mixed, byte[] opusVoice, byte[] opusBoard, byte[] opusMixed) {}

	// The best each phone understands. Older ones get what they always did.
	private static void talk(Sound sound) {
		for (String n : group() ? PARTY : java.util.Set.of(peer)) {
			String key = n.toLowerCase();
			if (SPLIT.contains(key)) {
				if (sound.opusVoice() != null) send(n, Packet.AUDIO, sound.opusVoice());
				if (sound.opusBoard() != null) send(n, Packet.AUDIO, sound.opusBoard());
			} else if (OPUS.contains(key)) {
				if (sound.opusMixed() != null) send(n, Packet.AUDIO, sound.opusMixed());
			} else if (FULL.contains(key)) {
				byte[] lower = Voice.resample(sound.mixed(), sound.mixed().length, Voice.RATE, 24000);
				send(n, Packet.AUDIO, ENCODERS.computeIfAbsent(key, k -> new Voice.Encoder()).pack(lower, lower.length));
			} else {
				send(n, Packet.AUDIO, Voice.resample(sound.mixed(), sound.mixed().length, Voice.RATE, 16000));
			}
		}
	}

	static void send(String to, byte kind, byte[] data) {
		if (demo && kind != Packet.TEXT) return;
		// With a relay set up, everything goes through it. Otherwise the Minecraft server passes it on.
		boolean server = Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(Packet.TYPE);
		// The relay is used when they are on it, or when this server cannot pass anything on.
		if (Relay.ready() && (Relay.online(to) || !server)) Relay.send(to, kind, data);
		else if (server) ClientPlayNetworking.send(new Packet(to, kind, data));
	}

	public static boolean reachable(String name) {
		return Relay.online(name) || ClientPlayNetworking.canSend(Packet.TYPE);
	}

	// Newest first: {name, what happened}.
	public static final java.util.List<String[]> RECENTS = new java.util.ArrayList<>();
	private static long dialledAt;

	private static void recent(String name, String what) {
		RECENTS.add(0, new String[] {name, what, java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))});
		if (RECENTS.size() > 6) RECENTS.remove(6);
	}

	private static void tell(String message) {
		var player = Minecraft.getInstance().player;
		if (player != null) player.sendOverlayMessage(Component.literal(message));
	}

	// Nobody should be left "calling..." forever.
	public static void tick() {
		Ringtone.tick();
		if (group()) {
			for (String n : java.util.List.copyOf(PARTY)) if (gone(n)) drop(n);
			// Everyone left before we got in.
			if (state == State.TALKING && PARTY.isEmpty() && System.currentTimeMillis() - startedAt > 10000) hangUp();
		} else if (state != State.IDLE && !demo && gone(peer)) {
			tell(peer + " left, call ended");
			reset();
		}
		if (joining && state == State.CALLING && System.currentTimeMillis() - dialledAt > 5000) {
			tell("That call has ended");
			hangUp();
		}
		if (state == State.CALLING && System.currentTimeMillis() - dialledAt > 30000) {
			tell("No answer from " + peer);
			hangUp();
		}
	}

	public static void send(byte kind, byte[] data) {
		if (!group()) send(peer, kind, data);
		// Sound and pictures only go to people who joined.
		else for (String n : kind == Packet.AUDIO || kind == Packet.VIDEO ? PARTY : MEMBERS) send(n, kind, data);
	}

	public static void test() {
		if (state != State.IDLE) return;
		peer = "Test call";
		video = true;
		demo = true;
		start();
	}

	// Names of the microphones that can record in the format the call uses.
	public static java.util.List<String> microphones() {
		var names = new java.util.ArrayList<String>();
		var full = new javax.sound.sampled.DataLine.Info(TargetDataLine.class, FORMAT);
		var plain = new javax.sound.sampled.DataLine.Info(TargetDataLine.class, PLAIN);
		for (var info : AudioSystem.getMixerInfo()) {
			var mixer = AudioSystem.getMixer(info);
			if (mixer.isLineSupported(full) || mixer.isLineSupported(plain)) names.add(info.getName());
		}
		return names;
	}

	private static TargetDataLine openMic() throws Exception {
		for (var info : AudioSystem.getMixerInfo()) {
			if (!info.getName().equals(Skin.mic)) continue;
			for (AudioFormat format : new AudioFormat[] {FORMAT, MIDDLE, PLAIN}) {
				try {
					TargetDataLine line = (TargetDataLine) AudioSystem.getMixer(info).getLine(new javax.sound.sampled.DataLine.Info(TargetDataLine.class, format));
					line.open(format);
					return line;
				} catch (Exception e) {
					// Try the next format, then the default microphone.
				}
			}
		}
		// Nothing chosen, or the chosen one is unplugged: use the default.
		try {
			TargetDataLine line = AudioSystem.getTargetDataLine(FORMAT);
			line.open(FORMAT);
			return line;
		} catch (Exception e) {
			TargetDataLine line = AudioSystem.getTargetDataLine(PLAIN);
			line.open(PLAIN);
			return line;
		}
	}

	public static void dial(String name, boolean withVideo) {
		if (state != State.IDLE) {
			tell("You are already on a call");
			return;
		}
		if (!reachable(name)) {
			tell(Relay.ready() ? name + " is not connected to the relay" : "This server has no Pocket Phone. Relay: " + Relay.status);
			return;
		}
		dialledAt = System.currentTimeMillis();
		recent(name, "outgoing");
		peer = name;
		video = withVideo;
		state = State.CALLING;
		send(withVideo ? Packet.RING_VIDEO : Packet.RING, new byte[0]);
	}

	public static void accept() {
		send(Packet.ACCEPT, new byte[0]);
		start();
	}

	public static void hangUp() {
		if (state != State.IDLE) send(Packet.END, new byte[0]);
		reset();
	}

	// When you left the world during a call, or 0.
	private static long awaySince;
	// When each person was first missing from the player list.
	private static final java.util.Map<String, Long> MISSING = new java.util.HashMap<>();
	private static final int GRACE = 20000;

	// Changing servers takes you out of the world for a moment, so a call waits instead of ending.
	public static void away() {
		if (state == State.IDLE) return;
		if (state != State.TALKING) {
			hangUp();
			return;
		}
		if (awaySince == 0) awaySince = System.currentTimeMillis();
		else if (System.currentTimeMillis() - awaySince > GRACE) {
			hangUp();
			Relay.close();
		}
	}

	public static void back() {
		awaySince = 0;
	}

	// True once someone has been gone too long to be only changing servers.
	private static boolean gone(String name) {
		if (Phone.online(name)) {
			MISSING.remove(name);
			return false;
		}
		return System.currentTimeMillis() - MISSING.computeIfAbsent(name, k -> System.currentTimeMillis()) > GRACE;
	}

	public static void reset() {
		awaySince = 0;
		MISSING.clear();
		if (state == State.TALKING || state == State.CALLING) {
			Phone.callEnded(peer, video, groupId, state == State.TALKING ? (System.currentTimeMillis() - startedAt) / 1000 : -1);
		}
		// Leaving while others are still talking means you can come back.
		if (group() && state == State.TALKING && !PARTY.isEmpty()) LIVE.put(groupId, new Live(video, System.currentTimeMillis()));
		else if (group() && state != State.RINGING) LIVE.remove(groupId);
		joining = false;
		state = State.IDLE;
		Ringtone.stop();
		groupId = "";
		MEMBERS.clear();
		PARTY.clear();
		FACES.clear();
		VOICES.values().forEach(Playback::close);
		VOICES.clear();
		BOARDS.values().forEach(Playback::close);
		BOARDS.clear();
		BOARD_DECODERS.clear();
		SPLIT.clear();
		FULL.clear();
		ENCODERS.clear();
		OPUS.clear();
		DECODERS.clear();
		opusWanted = false;
		Soundboard.stop();
		Soundboard.open = false;
		Video.hasFrame = false;
		muted = false;
		speakerOff = false;
		cameraOff = false;
		demo = false;
		Video.self = null;
		TargetDataLine m = mic;
		mic = null;
		if (m != null) m.close();
	}

	public static void receive(Packet p) {
		boolean ring = p.kind() == Packet.RING || p.kind() == Packet.RING_VIDEO;
		if (p.kind() != Packet.TEXT && !Privacy.blocked(p.peer()) && groupPacket(p)) return;
		if (Privacy.blocked(p.peer())) {
			if (ring) send(p.peer(), Packet.END, new byte[0]);
			return;
		}
		if (p.kind() == Packet.TEXT) {
			Messages.receive(p.peer(), p.data(), Phone.openChat());
		} else if (ring) {
			if (Privacy.quiet || state != State.IDLE) Messages.missedCall(p.peer());
			recent(p.peer(), state != State.IDLE || Privacy.quiet ? "missed" : "incoming");
			if (state != State.IDLE || Privacy.quiet) {
				send(p.peer(), Packet.END, new byte[0]);
				return;
			}
			peer = p.peer();
			video = p.kind() == Packet.RING_VIDEO;
			state = State.RINGING;
		} else if (p.peer().equalsIgnoreCase(peer) && state != State.IDLE) {
			if (p.kind() == Packet.ACCEPT && state == State.CALLING) start();
			else if (p.kind() == Packet.END) {
				if (state == State.CALLING) tell(peer + " declined or could not be reached");
				// They gave up before you answered.
				if (state == State.RINGING) Messages.missedCall(peer);
				reset();
			}
			else if (state == State.TALKING && p.kind() == Packet.AUDIO) {
				listen(p.peer(), p.data());
			} else if (state == State.TALKING && p.kind() == Packet.VIDEO && video) {
				// An empty picture means they turned their camera off.
				if (p.data().length > 0) Video.show(p.data());
				else Video.hasFrame = false;
			}
		}
	}

	private static void start() {
		state = State.TALKING;
		startedAt = System.currentTimeMillis();
		try {
			TargetDataLine line = openMic();
			line.start();
			mic = line;
			SourceDataLine board = AudioSystem.getSourceDataLine(FORMAT);
			board.open(FORMAT, Voice.RATE / 5);
			board.start();
			Thread thread = new Thread(() -> {
				int rate = (int) line.getFormat().getSampleRate();
				// 40 ms at a time, so there is little delay.
				byte[] buffer = new byte[rate / 25 * 2];
				Denoise denoise = new Denoise();
				// Each kind of sound needs its own packer, as Opus remembers what came before.
				Voice.OpusOut voicePacker = new Voice.OpusOut(), boardPacker = new Voice.OpusOut(), mixedPacker = new Voice.OpusOut();
				for (int count = 0; mic == line; count++) {
					int read = line.read(buffer, 0, buffer.length);
					if (read <= 0) continue;
					byte[] heard = rate != Voice.RATE ? Voice.resample(buffer, read, rate, Voice.RATE) : java.util.Arrays.copyOf(buffer, read);
					int strength = Config.noise;
					if (strength > 0) denoise.process(heard, heard.length, strength);
					byte[] voice = muted ? null : heard;
					byte[] effect = Soundboard.next(heard.length);
					if (!speakerOff) Soundboard.hear(board, effect);
					byte[] mixed = both(voice, effect);
					// Packing takes some work, so it is done here and not on the game's thread.
					boolean pack = opusWanted;
					Sound sound = mixed == null ? null : new Sound(voice, effect, mixed,
							pack && voice != null ? voicePacker.pack(voice) : null,
							pack && effect != null ? boardPacker.packBoard(effect) : null,
							pack ? mixedPacker.pack(mixed) : null);
					boolean greet = count % 25 == 0;
					Minecraft.getInstance().execute(() -> {
						if (mic != line || Minecraft.getInstance().player == null) return;
						if (greet) {
							send(Packet.AUDIO, Voice.HELLO);
							send(Packet.AUDIO, Voice.HELLO_OPUS);
							send(Packet.AUDIO, Voice.HELLO_SPLIT);
						}
						if (sound != null) talk(sound);
					});
				}
				board.close();
			}, "phone-mic");
			thread.setDaemon(true);
			thread.start();
		} catch (Exception e) {
			Minecraft.getInstance().player.sendOverlayMessage(Component.literal("No microphone or speaker: " + e.getMessage()));
		}
	}
}
