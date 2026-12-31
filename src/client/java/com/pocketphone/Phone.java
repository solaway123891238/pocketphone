package com.pocketphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

// Everything on the phone's screen is painted here into one texture.
public final class Phone {
	public static final int W = 180, H = 320;
	// The screen is laid out on a 180 by 320 grid and painted this many times sharper.
	private static final int SHARP = Config.SHARPNESS;
	public static final Identifier ID = Identifier.fromNamespaceAndPath("pocketphone", "screen");
	record Row(String label, Color color, Runnable action) {}
	private record Hit(java.awt.Rectangle area, int row) {}
	// Where each button was last painted, so a click can find it.
	private static final List<Hit> HITS = new ArrayList<>();

	public static String typed = "";
	private static List<String> mics = List.of(), pictures = List.of();
	private static String app = "Home", intent = "";
	static String selected;
	static int cursor;
	// Set while the wheel is moving a list, so it does not jump back to the selection.
	static boolean free;
	// Set after the first tap on "Delete group".
	static boolean sure;
	private static double wheel;
	private static int ticks, lastSentAt, captureAt;
	private static long lastShot;
	private static int shots;
	private static byte[] lastSent;
	private static DynamicTexture texture;
	private static CameraType oldCamera, lastView;
	// FaceTime starts on the selfie camera, so the other person sees you move.
	private static boolean front = true, capturing, callChat;
	// The second row of FaceTime buttons.
	private static boolean more;
	// Set while a call carries on behind the home screen or another app.
	static boolean minimized;
	// Set while the phone is sliding away before its screen closes.
	static boolean closing;
	// The phone stays in your offhand until you press Escape on the home screen.
	static boolean held;
	// The "call ended" page.
	private static String endedName = "", endedGroup = "";
	private static long endedAt, endedSeconds;
	private static boolean endedVideo, dirty;
	private static final Color GREY = new Color(0x2C2C2E), BLUE = new Color(0x0A84FF),
			GREEN = new Color(0x248A3D), RED = new Color(0xD70015),
			GLASS = new Color(0x6E6E73), LIT = new Color(0xE5E5EA);
	// Row number used for the bar at the bottom that goes home.
	private static final int HOME_BAR = -2, TOP_BAR = -3, BANNER = -4, RETURN = -5;
	// The last picture sent to the graphics card, to skip unchanged pixels.
	private static final int[] SENT = new int[W * H * SHARP * SHARP];

	// Animation state. Times are in seconds.
	private static final BufferedImage SCREEN = new BufferedImage(W * SHARP, H * SHARP, BufferedImage.TYPE_INT_ARGB),
			OLD = new BufferedImage(W * SHARP, H * SHARP, BufferedImage.TYPE_INT_ARGB),
			OUT = new BufferedImage(W * SHARP, H * SHARP, BufferedImage.TYPE_INT_ARGB);
	private static final int[] PIXELS = new int[W * H * SHARP * SHARP];
	private static final Anim.Spring OPEN = new Anim.Spring(0, 420, 34), ISLAND = new Anim.Spring(50, 500, 34),
			RING_X = new Anim.Spring(0, 900, 55), RING_Y = new Anim.Spring(0, 900, 55), SCROLL = new Anim.Spring(0, 700, 50);
	// How far each button is "lifted" because it is selected.
	private static final Map<Integer, Anim.Spring> LIFT = new HashMap<>();
	private static double now, dt, bootAt, viewAt, tapAt = -9, videoAt = -9;
	// Keep repainting smoothly until this time.
	private static double busyUntil;
	private static double originX = W / 2.0, originY = H / 2.0, tapX, tapY;
	private static String view = "";
	static int scroll;
	private static boolean sliding, hadVideo, snapRing = true;
	private static Color caseShade;
	private static BufferedImage wallpaper, wallpaperSource;

	private static boolean wanted() {
		return Call.state != Call.State.IDLE && Call.state != Call.State.RINGING || ended()
				|| !closing && (held || Minecraft.getInstance().gui.screen() instanceof PhoneScreen);
	}

	// Stays true while the phone is still sliding away.
	public static boolean isOut() {
		return texture != null && (wanted() || OPEN.value > 0.01);
	}

	// 0 is put away, 1 is fully out. It bounces slightly past 1.
	public static float openAmount() {
		return (float) OPEN.value;
	}

	static boolean ended() {
		return Call.state == Call.State.IDLE && System.currentTimeMillis() - endedAt < 5000;
	}

	static boolean onHome() {
		return !ended() && !callUp() && app.equals("Home");
	}

	// The call screen is the one showing.
	static boolean callUp() {
		return Call.state != Call.State.IDLE && !minimized;
	}

	// Seconds is -1 for a call that was never answered.
	static void callEnded(String name, boolean video, String group, long seconds) {
		endedName = name;
		endedVideo = video;
		endedGroup = group;
		endedSeconds = seconds;
		// Do not interrupt whatever else you were doing on the phone.
		endedAt = minimized ? 0 : System.currentTimeMillis();
		if (minimized && Minecraft.getInstance().player != null) {
			Minecraft.getInstance().player.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Call ended"));
		}
		minimized = false;
		callChat = false;
		poke();
	}

	private static void callBack() {
		endedAt = 0;
		var chat = Messages.get(endedGroup);
		if (chat != null) Call.dialGroup(chat, endedVideo);
		else if (endedName.equals("Test call")) Call.test();
		else if (endedGroup.isEmpty()) Call.dial(endedName, endedVideo);
	}

	static boolean filming() {
		return Call.state == Call.State.TALKING && Call.video;
	}

	// While you are writing something, the letter keys must not walk you around.
	static boolean typing() {
		return callChat || !callUp() && !ended() && List.of("Contacts", "Chat", "NewGroup", "GroupInfo", "YouTube", "Browser", "Google", "Snake", "Flappy", "Tetris").contains(app);
	}

	static boolean on(String name) {
		return !callUp() && !ended() && app.equals(name);
	}

	static boolean usingCamera() {
		return on("Camera") && !closing && Minecraft.getInstance().gui.screen() instanceof PhoneScreen;
	}

	// Extra tilt in degrees: the phone buzzes in short bursts while it rings.
	public static float shake() {
		if (Call.state != Call.State.RINGING || now % 1.2 > 0.5) return 0;
		return (float) (Math.sin(now * 55) * 2.5);
	}

	public static float size() {
		return Config.size / 100F;
	}

	// Called every rendered frame. Repaints at most about 60 times a second, and at once after input.
	public static void frame() {
		var mc = Minecraft.getInstance();
		if (mc.player == null || texture == null) return;
		double time = System.nanoTime() / 1e9;
		boolean live = time < busyUntil || ended() || Call.state != Call.State.IDLE || on("Camera") || on("Snake") || on("Flappy") || on("Tetris") || on("YouTube") && YouTube.playing || on("Spotify") || on("Browser")
				|| wanted() && Skin.animated() && !Screens.custom(app)
				|| Math.abs(OPEN.target - OPEN.value) > 0.005 || Notify.banner() != null && Notify.slide() < 1;
		// A still screen only needs the clock and text cursor kept up to date.
		// Opening and page changes animate for under a second.
		boolean moving = time - bootAt < 1 || time - viewAt < 0.6;
		boolean busy = time < busyUntil || moving || wanted() != (OPEN.target == 1);
		if (!dirty && time - now < (live || busy ? busy ? 0.015 : 0.033 : typing() ? 0.25 : 0.5)) return;
		dirty = false;
		dt = Math.min(0.1, time - now);
		now = time;
		boolean wanted = wanted();
		if (Call.state != Call.State.IDLE) closing = false;
		if (Call.state == Call.State.IDLE || Call.state == Call.State.RINGING) minimized = false;
		if (Call.state == Call.State.IDLE) callChat = false;
		if (Call.state != Call.State.TALKING) more = false;
		if (wanted && OPEN.value <= 0.01 && OPEN.target == 0) {
			// Freshly taken out: wake the screen and pop the icons in.
			bootAt = viewAt = now;
			view = "";
			snapRing = true;
		}
		OPEN.target = wanted ? 1 : 0;
		OPEN.update(dt);
		if (!wanted && OPEN.value < 0.01) OPEN.snap(0);
		if (isOut()) paint();
	}

	static void poke() {
		busyUntil = System.nanoTime() / 1e9 + 0.8;
		dirty = true;
	}

	static boolean online(String name) {
		var mc = Minecraft.getInstance();
		return Relay.online(name) || mc.player.connection.getOnlinePlayers().stream()
				.anyMatch(info -> info.getProfile().name().equalsIgnoreCase(name));
	}

	static void hit(int x, int y, int w, int h, int row) {
		HITS.add(new Hit(new java.awt.Rectangle(x, y, w, h), row));
	}

	// The conversation on screen right now, or an empty string.
	static String openChat() {
		if (!(Minecraft.getInstance().gui.screen() instanceof PhoneScreen)) return "";
		if (callChat) return Call.chatId();
		return on("Chat") ? selected : "";
	}

	private static boolean chatting() {
		return callChat || on("Chat");
	}

	private static void open(String chat) {
		selected = chat;
		go("Chat");
	}

	private static List<String> sounds = List.of();

	static void refresh() {
		pictures = Skin.pictures();
		sounds = Ringtone.files();
		poke();
	}

	static void go(String next) {
		if (app.equals("Browser") && !next.equals("Browser")) Browser.close();
		if (next.equals("Background")) pictures = Skin.pictures();
		if (next.equals("Ringtone")) sounds = Ringtone.files();
		else if (app.equals("Ringtone")) Ringtone.stop();
		if (next.equals("Camera")) Apps.openCamera();
		if (next.equals("Photos")) Apps.openPhotos();
		if (next.equals("Snake")) Apps.stopSnake();
		if (next.equals("Flappy")) Apps.stopFlappy();
		if (next.equals("Tetris")) Tetris.stop();
		app = next;
		typed = "";
		if (next.equals("Google")) Web.open();
		free = sure = false;
		endedAt = 0;
		wheel = 0;
		scroll = 0;
		Screens.threadScroll = 0;
		if (next.equals("NewGroup")) Screens.PICKED.clear();
		if (next.equals("Chat")) {
			Messages.read(selected);
			Notify.dismiss(selected);
		}
		// Start on the most useful button.
		cursor = switch (next) {
			case "Chat", "Person" -> 1;
			case "Contacts", "NewGroup", "Notifications" -> 2;
			case "Messages" -> 3;
			// Play sits between previous and next.
			case "Spotify" -> 1;
			default -> 0;
		};
		poke();
	}

	static void contacts(String then) {
		go("Contacts");
		intent = then;
	}

	private static void pick(String name) {
		if (intent.equals("chat")) {
			open(Messages.direct(name).id);
			return;
		}
		if (intent.equals("chess")) {
			Chess.invite(name);
			return;
		}
		selected = name;
		if (intent.equals("call")) Call.dial(name, false);
		else if (intent.equals("video")) Call.dial(name, true);
		go("Person");
	}

	private static List<Row> rows() {
		var mc = Minecraft.getInstance();
		List<Row> rows = new ArrayList<>();
		if (callUp()) {
			if (callChat) {
				rows.add(new Row("Back", GREY, () -> callChat = false));
				rows.add(new Row("Send", BLUE, Phone::send));
				rows.add(new Row("Info", GREY, () -> {}));
				rows.add(new Row("Photo", GREY, () -> Uploads.pickForChat(Call.group() ? Call.chatId() : Messages.direct(Call.peer).id)));
				return rows;
			}
			if (Soundboard.open && Call.state == Call.State.TALKING) {
				Soundboard.rows(rows);
				return rows;
			}
			if (Call.state == Call.State.RINGING) {
				rows.add(new Row("decline", RED, Call::hangUp));
				rows.add(new Row("accept", GREEN, Call::accept));
				return rows;
			}
			if (Call.state == Call.State.TALKING) {
				// FaceTime keeps the main buttons in a bar and the rest behind "more". Voice calls show them all.
				boolean extras = !Call.video || more;
				rows.add(new Row("mute", Call.muted ? LIT : GLASS, () -> Call.muted = !Call.muted));
				if (Call.video) {
					rows.add(new Row("camera", Call.cameraOff ? GLASS : LIT, Phone::toggleCamera));
					boolean selfie = Minecraft.getInstance().options.getCameraType() == CameraType.THIRD_PERSON_FRONT;
					rows.add(new Row("flip", selfie ? LIT : GLASS, () -> {
						// With the camera off, flip turns it back on.
						if (Call.cameraOff) toggleCamera();
						else {
							front = !selfie;
							lastView = null;
						}
					}));
				}
				if (extras) {
				rows.add(new Row("speaker", Call.speakerOff ? GLASS : LIT, () -> Call.speakerOff = !Call.speakerOff));
				rows.add(new Row("sounds", GLASS, () -> {
					Soundboard.open = true;
					cursor = 0;
				}));
				if (!Call.demo && (!Call.group() || Messages.get(Call.chatId()) != null)) rows.add(new Row("message", GLASS, () -> {
					typed = "";
					cursor = 1;
					Screens.threadScroll = 0;
					Messages.read(Call.chatId());
					Notify.dismiss(Call.chatId());
					callChat = true;
				}));
					rows.add(new Row("home", GLASS, Phone::leaveCallScreen));
				}
				if (Call.video) rows.add(new Row("more", more ? LIT : GLASS, () -> {
					more = !more;
					cursor = 3;
				}));
			}
			if (Call.state == Call.State.CALLING) rows.add(new Row("home", GLASS, Phone::leaveCallScreen));
			rows.add(new Row("end", RED, Call::hangUp));
			return rows;
		}
		if (ended()) {
			rows.add(new Row("Done", GREY, () -> endedAt = 0));
			rows.add(new Row("Call back", GREEN, Phone::callBack));
			return rows;
		}
		switch (app) {
			case "Home" -> {
				rows.add(new Row("Phone", GREEN, () -> contacts("call")));
				rows.add(new Row("Contacts", GREY, () -> contacts("")));
				rows.add(new Row("FaceTime", GREEN, () -> go("FaceTime")));
				rows.add(new Row("Spotify", new Color(0x1DB954), () -> go("Spotify")));
				rows.add(new Row("YouTube", RED, () -> go("YouTube")));
				rows.add(new Row("Camera", new Color(0x8E8E93), () -> go("Camera")));
				rows.add(new Row("Photos", new Color(0xFF9F0A), () -> go("Photos")));
				rows.add(new Row("Snake", new Color(0x34785A), () -> go("Snake")));
				rows.add(new Row("Flappy", new Color(0x0A9FD1), () -> go("Flappy")));
				rows.add(new Row("Tetris", new Color(0x5E5CE6), () -> go("Tetris")));
				rows.add(new Row("Chess", new Color(0x7A5535), () -> {
					Chess.open = null;
					go("Chess");
				}));
				rows.add(new Row("Google", BLUE, () -> go("Google")));
				rows.add(new Row("Messages", new Color(0x30C852), () -> go("Messages")));
				rows.add(new Row("Settings", new Color(0x636366), () -> go("Settings")));
			}
			case "FaceTime" -> {
				rows.add(new Row("Home", GREY, () -> go("Home")));
				rows.add(new Row("New FaceTime", GREEN, () -> contacts("video")));
				for (String[] call : Call.RECENTS) rows.add(new Row(call[0], GREY, () -> faceTime(call[0])));
				return rows;
			}
			case "Settings" -> {
				rows.add(new Row("Profile photo", GREY, Uploads::pickAvatar));
				if (Avatars.photo(Messages.me()) != null) rows.add(new Row("Use my skin head", GREY, Avatars::removeMine));
				rows.add(new Row("Case color", GREY, () -> go("Case")));
				rows.add(new Row("Background", GREY, () -> go("Background")));
				rows.add(new Row(tick(Config.blocky) + "Blocky style", GREY, Config::toggleBlocky));
				rows.add(new Row(tick(Updater.enabled) + "Auto update", GREY, Updater::toggle));
				rows.add(new Row(Updater.label(), GREY, Updater::start));
				rows.add(new Row("Phone size", GREY, Config::stepSize));
				rows.add(new Row("Banner size: " + Config.bannerSize + "%", GREY, () -> {
					Config.stepBannerSize();
					Notify.preview();
				}));
				rows.add(new Row("Change controls", GREY, () -> {
					var game = Minecraft.getInstance();
					game.gui.setScreen(new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(null, game.options));
				}));
				rows.add(new Row("Ringtone", GREY, () -> go("Ringtone")));
				rows.add(new Row("Microphone", GREY, () -> {
					mics = Call.microphones();
					go("Microphone");
				}));
				rows.add(new Row("Noise filter", GREY, Config::stepNoise));
				rows.add(new Row("Volume", GREY, () -> {
					Volume.target = "";
					go("Volume");
				}));
				rows.add(new Row(tick(Privacy.quiet) + "Do not disturb", new Color(0x5E5CE6), Privacy::toggleQuiet));
				rows.add(new Row("Relay: " + shorten(Relay.status), GREY, () -> Minecraft.getInstance().gui.setScreen(new ConfigScreen(null))));
				rows.add(new Row("Notifications", GREY, () -> go("Notifications")));
				rows.add(new Row("Test FaceTime", GREEN, Call::test));
			}
			case "Volume" -> Volume.rows(rows);
			case "Case" -> {
				String[] names = {"Black", "Red", "Orange", "Green", "Blue", "Purple", "Pink"};
				int[] colors = {Skin.BLACK, 0xB3121F, 0xC65D00, 0x248A3D, 0x0A5FC4, 0x6B2FB3, 0xC2386F};
				for (int i = 0; i < names.length; i++) {
					int color = colors[i];
					rows.add(new Row(tick(Skin.caseColor == color) + names[i], new Color(color), () -> Skin.setCaseColor(color)));
				}
			}
			case "Background" -> {
				List<String> names = new ArrayList<>(List.of(Skin.PRESETS));
				names.addAll(pictures);
				rows.add(new Row("+ Upload picture or GIF", BLUE, Uploads::pickPicture));
				for (String name : names) {
					rows.add(new Row(tick(Skin.backgroundName.equals(name)) + shorten(name), GREY, () -> Skin.setBackground(name)));
				}
				if (pictures.contains(Skin.backgroundName)) {
					String current = Skin.backgroundName;
					rows.add(new Row("Remove this picture", RED, () -> Skin.removePicture(current)));
				}
				rows.add(new Row("Open phone folder", GREY, () -> Util.getPlatform().openUri(Skin.DIR.toUri())));
			}
			case "Ringtone" -> {
				rows.add(new Row("+ Upload a sound", BLUE, Uploads::pickSound));
				rows.add(new Row(tick(Ringtone.chosen.isEmpty()) + "Bell", GREY, () -> Ringtone.choose("")));
				for (String name : sounds) {
					rows.add(new Row(tick(Ringtone.chosen.equals(name)) + shorten(name), GREY, () -> Ringtone.choose(name)));
				}
				if (sounds.contains(Ringtone.chosen)) {
					String current = Ringtone.chosen;
					rows.add(new Row("Remove this sound", RED, () -> Ringtone.remove(current)));
				}
			}
			case "Microphone" -> {
				rows.add(new Row(tick(Skin.mic.isEmpty()) + "System default", GREY, () -> Skin.setMic("")));
				for (String name : mics) {
					rows.add(new Row(tick(Skin.mic.equals(name)) + shorten(name), GREY, () -> Skin.setMic(name)));
				}
			}
			case "Messages" -> {
				rows.add(new Row("Home", GREY, () -> go("Home")));
				rows.add(new Row("New message", BLUE, () -> contacts("chat")));
				rows.add(new Row("New group", BLUE, () -> go("NewGroup")));
				for (var chat : Messages.list()) rows.add(new Row(chat.id, GREY, () -> open(chat.id)));
				return rows;
			}
			case "Contacts" -> {
				rows.add(new Row("Home", GREY, () -> go("Home")));
				rows.add(new Row("Add", BLUE, () -> { Contacts.add(typed); typed = ""; }));
				for (String name : Contacts.LIST) {
					if (name.toLowerCase().contains(typed.toLowerCase())) rows.add(new Row(name, GREY, () -> pick(name)));
				}
				return rows;
			}
			case "Person" -> {
				rows.add(new Row("Contacts", GREY, () -> contacts("")));
				rows.add(new Row("message", BLUE, () -> open(Messages.direct(selected).id)));
				rows.add(new Row("call", BLUE, () -> Call.dial(selected, false)));
				rows.add(new Row("video", BLUE, () -> Call.dial(selected, true)));
				rows.add(new Row(Privacy.blocked(selected) ? "Unblock this caller" : "Block this caller", BLUE, () -> Privacy.toggleBlock(selected)));
				rows.add(new Row("Remove contact", RED, () -> { Contacts.remove(selected); contacts(""); }));
				return rows;
			}
			case "Chat" -> {
				rows.add(new Row("Back", GREY, () -> go("Messages")));
				rows.add(new Row("Send", BLUE, Phone::send));
				rows.add(new Row("Info", GREY, () -> {
					var chat = Messages.get(selected);
					if (chat == null) return;
					if (chat.group()) go("GroupInfo");
					else go("Details");
				}));
				rows.add(new Row("Photo", GREY, () -> Uploads.pickForChat(selected)));
				rows.add(new Row("Call", BLUE, () -> callChatWith(false)));
				rows.add(new Row("FaceTime", BLUE, () -> callChatWith(true)));
				if (Call.live(selected)) rows.add(new Row("Join", GREEN, () -> Call.join(Messages.get(selected))));
				return rows;
			}
			case "Details" -> {
				var chat = Messages.get(selected);
				rows.add(new Row("Back", GREY, () -> open(selected)));
				if (chat == null) return rows;
				rows.add(new Row("Hide alerts", GREY, () -> Messages.toggle(chat, false)));
				rows.add(new Row("Pin", GREY, () -> Messages.toggle(chat, true)));
				rows.add(new Row("Contact", GREY, () -> {
					selected = chat.name;
					go("Person");
				}));
				rows.add(new Row("Block", RED, () -> Privacy.toggleBlock(chat.name)));
				rows.add(new Row("Delete", RED, () -> {
					Messages.delete(chat.id);
					go("Messages");
				}));
				return rows;
			}
			case "GroupInfo" -> {
				var chat = Messages.get(selected);
				rows.add(new Row("Back", GREY, () -> open(selected)));
				if (chat == null) return rows;
				rows.add(new Row("Leave", RED, () -> {
					Messages.leave(chat.id);
					go("Messages");
				}));
				rows.add(new Row("Rename", BLUE, () -> {
					Messages.rename(chat.id, typed);
					typed = "";
				}));
				rows.add(new Row("Video", GREEN, () -> Call.dialGroup(chat, true)));
				rows.add(new Row("Audio", GREEN, () -> Call.dialGroup(chat, false)));
				if (Messages.owns(chat)) {
					rows.add(new Row("Delete", RED, () -> {
						if (!sure) {
							sure = true;
							return;
						}
						Messages.destroy(chat.id);
						go("Messages");
					}));
					rows.add(new Row("Add", BLUE, () -> go("AddMember")));
					for (String name : chat.members) {
						if (!name.equalsIgnoreCase(Messages.me())) rows.add(new Row(name, RED, () -> Messages.removeMember(chat.id, name)));
					}
				}
				return rows;
			}
			case "AddMember" -> {
				var chat = Messages.get(selected);
				if (chat != null && chat.members.size() < 8) for (String name : Contacts.LIST) {
					if (chat.members.stream().noneMatch(name::equalsIgnoreCase)) rows.add(new Row(name, GREY, () -> {
						Messages.addMember(chat.id, name);
						go("GroupInfo");
					}));
				}
			}
			case "NewGroup" -> {
				rows.add(new Row("Cancel", GREY, () -> go("Messages")));
				rows.add(new Row("Create", BLUE, () -> {
					if (Screens.PICKED.size() >= 2) open(Messages.createGroup(typed, List.copyOf(Screens.PICKED)).id);
				}));
				for (String name : Contacts.LIST) {
					rows.add(new Row(name, GREY, () -> {
						if (!Screens.PICKED.remove(name) && Screens.PICKED.size() < 7) Screens.PICKED.add(name);
					}));
				}
				return rows;
			}
			case "Notifications" -> {
				rows.add(new Row("Home", GREY, () -> go("Home")));
				rows.add(new Row("Clear", GREY, Notify.LIST::clear));
				for (var note : Notify.LIST) rows.add(new Row(note.chat(), GREY, () -> openNote(note.chat())));
				return rows;
			}
			case "Camera" -> {
				rows.add(new Row("Take photo", BLUE, () -> Apps.shoot = true));
				rows.add(new Row(Apps.selfie ? "Back camera" : "Selfie camera", GREY, () -> Apps.selfie = !Apps.selfie));
				rows.add(new Row("Filter: " + Apps.filterName(), GREY, Apps::nextFilter));
			}
			case "Photos" -> {
				rows.add(new Row("Next", GREY, Apps::next));
				rows.add(new Row("Use as wallpaper", BLUE, Apps::useAsWallpaper));
				rows.add(new Row("Delete", RED, Apps::delete));
			}
			case "Snake" -> rows.add(new Row("Start / restart", GREEN, Apps::startSnake));
			case "Flappy" -> rows.add(new Row("Flap (Space)", GREEN, Apps::flap));
			case "Tetris" -> rows.add(new Row("Start / restart", GREEN, Tetris::start));
			case "Spotify" -> {
				rows.add(new Row("Previous", GREY, () -> Spotify.key(177)));
				rows.add(new Row("Play / pause", GREEN, () -> Spotify.key(179)));
				rows.add(new Row("Next", GREY, () -> Spotify.key(176)));
			}
			case "Google" -> Web.rows(rows);
			case "Chess" -> Chess.rows(rows);
			case "YouTube" -> {
				if (!typed.isBlank()) rows.add(new Row("Search", RED, Phone::searchVideos));
				if (YouTube.playing) {
					rows.add(new Row(YouTube.paused ? "Resume" : "Pause", GREY, YouTube::togglePause));
					rows.add(new Row("Stop", RED, YouTube::stop));
				} else {
					for (String[] video : YouTube.results) {
						String name = video[0].length() > 26 ? video[0].substring(0, 24) + "..." : video[0];
						rows.add(new Row(name, GREY, () -> YouTube.play("https://www.youtube.com/watch?v=" + video[1])));
					}
				}
			}
			case "Browser" -> {
				rows.add(new Row("Page back", BLUE, Browser::back));
				rows.add(new Row("Reload", BLUE, Browser::reload));
			}
		}
		if (subpage()) rows.add(new Row("< Settings", GREY, Phone::leaveSubpage));
		else if (app.equals("AddMember")) rows.add(new Row("Back", GREY, () -> go("GroupInfo")));
		else if (!app.equals("Home")) rows.add(new Row("< Home", GREY, () -> go("Home")));
		return rows;
	}

	// With Edge or Chrome you get the real YouTube. Without it, results are listed here.
	private static void searchVideos() {
		if (typed.isBlank()) return;
		String words = typed.trim();
		typed = "";
		cursor = 0;
		if (Browser.available()) {
			YouTube.stop();
			web("https://m.youtube.com/results?search_query=" + URLEncoder.encode(words, StandardCharsets.UTF_8));
		} else YouTube.search(words);
	}

	// Opens a page inside the phone.
	static void web(String url) {
		go("Browser");
		Browser.open(url);
	}

	private static void leaveCallScreen() {
		callChat = false;
		minimized = true;
		go("Home");
	}

	// A recent entry may be a person or a group.
	private static void faceTime(String name) {
		var group = Messages.list().stream().filter(chat -> chat.group() && chat.name.equals(name)).findFirst().orElse(null);
		if (group != null) Call.dialGroup(group, true);
		else if (name.equals("Test call")) Call.test();
		else Call.dial(name, true);
	}

	private static void callChatWith(boolean video) {
		var chat = Messages.get(selected);
		if (chat == null || Call.state != Call.State.IDLE) return;
		if (chat.group()) Call.dialGroup(chat, video);
		else Call.dial(chat.name, video);
	}

	// The mouse wheel, or a trackpad, which sends many small steps.
	static void wheel(double dy) {
		poke();
		if (chatting()) {
			Screens.threadScroll = Math.max(0, Screens.threadScroll + (int) Math.round(dy * 24));
			return;
		}
		// On a Google article the wheel moves the text.
		if (on("Google") && Web.reading()) {
			Web.scroll(dy);
			return;
		}
		int size = rows().size(), count = size, visible = app.equals("Spotify") ? 3 : 7;
		switch (app) {
			case "Messages" -> { count = size - 3; visible = 5; }
			case "Contacts" -> { count = size - 2; visible = 6; }
			case "NewGroup", "Notifications" -> { count = size - 2; visible = 5; }
			case "FaceTime" -> { count = size - 2; visible = 5; }
			case "Home", "Person", "Details", "GroupInfo" -> count = 0;
			case "Chess" -> count = Chess.open != null ? 0 : size - 1;
			// The last row is the way back, which sits at the top of the screen.
			default -> { count = size - 1; if (Screens.light(app)) visible = 7; }
		}
		boolean scrolls = !callUp() && !ended() && count > visible;
		// Settings pages scroll by pixels, other lists by whole entries.
		if (scrolls && Screens.light(app) && !app.equals("FaceTime")) {
			free = true;
			wheel -= dy * 27;
			scroll = Math.max(0, scroll + (int) wheel);
			wheel -= (int) wheel;
			return;
		}
		wheel -= dy;
		int steps = (int) wheel;
		wheel -= steps;
		if (steps == 0) return;
		if (scrolls) {
			free = true;
			scroll = Math.max(0, Math.min(scroll + steps, count - visible));
		} else move(steps);
	}

	// Call this from the renderer before menus are drawn, so they never show on a call.
	public static void grabFrame() {
		if (!filming() || Call.cameraOff) return;
		long time = System.nanoTime();
		// A lost screenshot must not stop the camera for good.
		if (time - lastShot > 2_000_000_000L) shots = 0;
		// Each grab copies the whole game picture, so more than 20 a second makes the game stutter
		// and fills the connection. Groups use 15.
		// 30 a second, or 20 in a group.
		if (time - lastShot < (Call.PARTY.size() > 1 ? 49_000_000L : 32_000_000L)) return;
		if (Capture.grab(Phone::sendPicture)) {
			lastShot = time;
			return;
		}
		// The slow way copies the whole game picture, so keep it to 20 a second.
		if (shots >= 2 || time - lastShot < 48_000_000L) return;
		lastShot = time;
		shots++;
		Screenshot.takeScreenshot(Minecraft.getInstance().gameRenderer.mainRenderTarget(), Phone::sendFrame);
	}

	private static void send() {
		String chat = callChat ? Call.group() ? Call.chatId() : Messages.direct(Call.peer).id : selected;
		if (Messages.send(chat, typed)) {
			typed = "";
			Screens.threadScroll = 0;
		}
	}

	private static void openNote(String chat) {
		if (chat.equals("update")) go("Settings");
		else if (chat.startsWith("chess:")) Chess.show(chat.substring(6));
		else if (Messages.get(chat) != null) open(chat);
		Notify.dismiss(chat);
	}

	private static void toggleCamera() {
		Call.cameraOff = !Call.cameraOff;
		front = !Call.cameraOff;
		if (Call.cameraOff) {
			Video.self = null;
			Call.send(Packet.VIDEO, new byte[0]);
		}
	}

	private static boolean subpage() {
		return app.equals("Case") || app.equals("Background") || app.equals("Microphone") || app.equals("Ringtone") || app.equals("Volume");
	}

	// One person's volume goes back to the list first.
	private static void leaveSubpage() {
		if (app.equals("Volume") && !Volume.target.isEmpty()) {
			Volume.target = "";
			go("Volume");
		} else go("Settings");
	}

	private static String tick(boolean on) {
		return on ? "\u2713 " : "";
	}

	// True where letters you press are typed as text.
	static boolean writing() {
		return typing() && !on("Snake") && !on("Flappy") && !on("Tetris");
	}

	private static String shorten(String name) {
		return name.length() > 22 ? name.substring(0, 21) + "\u2026" : name;
	}

	// Right click goes back one step.
	public static void back() {
		poke();
		if (ended()) {
			endedAt = 0;
			return;
		}
		if (callChat) callChat = false;
		else if (callUp()) {
			Soundboard.open = false;
			more = false;
		}
		else if (app.equals("Home")) minimized = false;
		else if (subpage()) leaveSubpage();
		else if (app.equals("Person")) contacts("");
		else if (app.equals("Chess") && Chess.open != null) {
			Chess.open = null;
			go("Chess");
		}
		else if (app.equals("AddMember")) go("GroupInfo");
		else if (app.equals("Chat") || app.equals("NewGroup")) go("Messages");
		else if (app.equals("GroupInfo") || app.equals("Details")) open(selected);
		else go("Home");
	}

	public static void move(int by) {
		poke();
		if (chatting()) Screens.threadScroll = Math.max(0, Screens.threadScroll - by * 24);
		else {
			free = false;
			cursor = Math.floorMod(cursor + by, rows().size());
		}
	}

	public static void press() {
		poke();
		// Enter sends while you are in a conversation.
		if (chatting()) {
			send();
			return;
		}
		if (on("Google") && !typed.isBlank()) {
			Web.search();
			return;
		}
		// Enter plays what you typed.
		if (on("YouTube") && !typed.isBlank()) {
			searchVideos();
			return;
		}
		var rows = rows();
		int row = Math.min(cursor, rows.size() - 1);
		// After wheeling away, the first press only brings the selection back into view.
		if (free && HITS.stream().noneMatch(hit -> hit.row() == row)) {
			free = false;
			return;
		}
		for (Hit hit : HITS) {
			if (hit.row() == row) tap(hit, hit.area().getCenterX(), hit.area().getCenterY());
		}
		rows.get(row).action().run();
	}

	// Starts the ripple, and remembers where an app should zoom out from.
	private static void tap(Hit hit, double x, double y) {
		tapAt = now;
		tapX = x;
		tapY = y;
		if (app.equals("Home") && !callUp()) {
			originX = hit.area().getCenterX();
			originY = hit.area().y + 22;
		}
	}

	// The mouse is over this point of the screen.
	public static void hover(double x, double y) {
		if (OPEN.value < 0.9) return;
		for (Hit hit : HITS) {
			if (hit.row() >= 0 && hit.area().contains(x, y) && cursor != hit.row()) {
				cursor = hit.row();
				poke();
			}
		}
	}

	public static void tick(Minecraft mc) {
		if (mc.player == null) {
			// Leaving the world mid-call must not leave you stuck in the selfie view.
			if (oldCamera != null) mc.options.setCameraType(oldCamera);
			oldCamera = null;
			lastView = null;
			front = true;
			OPEN.snap(0);
			held = false;
			endedAt = 0;
			minimized = false;
			YouTube.stop();
			Browser.close();
			return;
		}
		if (texture == null) {
			texture = new SmoothTexture("phone", W * SHARP, H * SHARP);
			mc.getTextureManager().register(ID, texture);
		}
		boolean filming = filming() && !Call.cameraOff;
		if (!filming()) front = true;
		boolean camera = usingCamera();
		// On a call, flip picks between the selfie view and first person, whatever F5 was set to before.
		CameraType view = filming ? (front ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON)
				: camera && Apps.selfie ? CameraType.THIRD_PERSON_FRONT : null;
		if (view != null) {
			if (oldCamera == null) oldCamera = mc.options.getCameraType();
			if (view != lastView) mc.options.setCameraType(view);
		} else if (oldCamera != null) {
			mc.options.setCameraType(oldCamera);
			oldCamera = null;
		}
		lastView = view;
		ticks++;
		if (capturing && ticks - captureAt > 40) capturing = false;
		Call.tick();
		if (ticks % 40 == 0) {
			Messages.flush();
			Avatars.share();
		}
		if (on("Flappy") && mc.gui.screen() instanceof PhoneScreen) Apps.fly();
		frame();
		if (!isOut()) Browser.close();
		if (on("Tetris") && mc.gui.screen() instanceof PhoneScreen) Tetris.tick();
		if (!isOut()) {
			// Putting the phone away stops the video.
			if (YouTube.playing) YouTube.stop();
			return;
		}
		if (app.equals("Spotify") && ticks % 60 == 0) {
			Spotify.refresh();
			poke();
		}
		if (on("Snake") && mc.gui.screen() instanceof PhoneScreen && ticks % 3 == 0) Apps.step();
		if (ticks % 40 == 0) {
			Contacts.LIST.forEach(Relay::ask);
			if (selected != null && !selected.startsWith("#")) Relay.ask(selected);
		}
		if (ticks % 2 != 0) return;
		// Video runs at about 5 frames a second to leave room for the game.
		if (camera && !capturing && ticks % 4 == 0) {
			capturing = true;
			captureAt = ticks;
			Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					if (usingCamera()) Apps.capture(image);
				} finally {
					capturing = false;
				}
			});
		}
	}

	private static void sendFrame(NativeImage image) {
		shots = Math.max(0, shots - 1);
		if (Call.state != Call.State.TALKING || !Call.video || Call.cameraOff) {
			image.close();
			return;
		}
		Video.encode(image, Phone::deliver);
	}

	private static void sendPicture(java.awt.image.BufferedImage picture) {
		if (Call.state == Call.State.TALKING && Call.video && !Call.cameraOff) Video.encode(picture, Phone::deliver);
	}

	private static void deliver(byte[] data) {
			if (Call.state != Call.State.TALKING || Call.cameraOff) {
				Video.self = null;
				return;
			}
			// A picture that has not changed is only resent once a second.
			if (java.util.Arrays.equals(data, lastSent) && ticks - lastSentAt < 20) return;
			lastSent = data;
			lastSentAt = ticks;
			Call.send(Packet.VIDEO, data);
			// In a test call your own picture comes straight back.
			if (Call.demo) Video.show(data);
	}

	private static void center(Graphics2D g, String text, int y) {
		g.drawString(text, (W - g.getFontMetrics().stringWidth(text)) / 2, y);
	}

	// Up and down jump a whole row of icons on the home screen.
	public static void vertical(int by) {
		move(callUp() ? by : app.equals("Home") ? by * 3 : app.equals("Chess") && Chess.open != null ? by * 8 : by);
	}

	// Fills the area with the picture, cropping the edges so it is not stretched.
	private static void cover(Graphics2D g, BufferedImage picture, java.awt.Shape shape, int x, int y, int w, int h) {
		double scale = Math.max((double) w / picture.getWidth(), (double) h / picture.getHeight());
		int width = (int) Math.ceil(picture.getWidth() * scale), height = (int) Math.ceil(picture.getHeight() * scale);
		var old = g.getClip();
		g.clip(shape);
		g.drawImage(picture, x + (w - width) / 2, y + (h - height) / 2, width, height, null);
		g.setClip(old);
	}

	private static Graphics2D pen(BufferedImage img) {
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		if (img == SCREEN || img == OUT) g.scale(SHARP, SHARP);
		return g;
	}

	private static void fade(Graphics2D g, double alpha) {
		g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Anim.clamp(alpha)));
	}

	private static double lift(int row) {
		var spring = LIFT.computeIfAbsent(row, key -> new Anim.Spring(0, 700, 34));
		spring.target = row == cursor ? 1 : 0;
		return spring.update(dt);
	}

	// 1 right after a tap on the selected button, fading to 0.
	private static double pressed(int row) {
		return row == cursor ? 1 - Anim.clamp((now - tapAt) / 0.18) : 0;
	}

	// The custom picture is scaled once, not on every frame.
	private static BufferedImage wallpaper() {
		if (wallpaperSource != Skin.background) {
			wallpaperSource = Skin.background;
			wallpaper = new BufferedImage((W - 16) * SHARP, (H - 16) * SHARP, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = pen(wallpaper);
			g.scale(SHARP, SHARP);
			cover(g, wallpaperSource, new java.awt.Rectangle(0, 0, W - 16, H - 16), 0, 0, W - 16, H - 16);
			g.dispose();
		}
		return wallpaper;
	}

	private static BufferedImage scenery;
	private static String sceneryName = "";

	private static void paintBackground(Graphics2D g) {
		if (Skin.background != null) {
			g.setColor(Color.BLACK);
			g.fillRect(0, 0, W, H);
			g.drawImage(Skin.gif != null ? Skin.gif.at(now) : wallpaper(), 8, 8, W - 16, H - 16, null);
			return;
		}
		if (Backdrop.EFFECTS.contains(Skin.backgroundName)) {
			Graphics2D moving = (Graphics2D) g.create();
			paintScenery(moving);
			Backdrop.effect(moving, Skin.backgroundName, now);
			moving.dispose();
			return;
		}
		if (scenery == null || !sceneryName.equals(Skin.backgroundName)) {
			sceneryName = Skin.backgroundName;
			scenery = new BufferedImage(W * SHARP, H * SHARP, BufferedImage.TYPE_INT_ARGB);
			Graphics2D s = pen(scenery);
			s.scale(SHARP, SHARP);
			paintScenery(s);
			s.dispose();
		}
		g.drawImage(scenery, 0, 0, W, H, null);
	}

	private static void paintScenery(Graphics2D g) {
		int[] shades = Skin.shades();
		g.setPaint(new java.awt.GradientPaint(0, 0, new Color(shades[0]), 0, H, new Color(shades[1])));
		g.fillRect(0, 0, W, H);
		if (Skin.backgroundName.equals("Black") || Backdrop.EFFECTS.contains(Skin.backgroundName)) return;
		// Soft glowing circles.
		float[] stops = {0, 1};
		for (int[] glow : new int[][] {{35, 80, 90}, {160, 210, 110}, {50, 300, 100}}) {
			Color tint = new Color(shades[1] >> 16 & 255, shades[1] >> 8 & 255, shades[1] & 255, 150);
			g.setPaint(new java.awt.RadialGradientPaint(glow[0], glow[1], glow[2], stops, new Color[] {tint, new Color(tint.getRGB() & 0xFFFFFF, true)}));
			g.fillRect(0, 0, W, H);
		}
	}

	private static void paintHome(Graphics2D g) {
		paintBackground(g);
		double dock = 1 - Anim.easeOut((now - bootAt - 0.1) / 0.35);
		g.setColor(new Color(255, 255, 255, 60));
		Ui.fillRoundRect(g, 12, 254 + (int) (70 * dock), 156, 56, 22, 22);
		var apps = rows();
		cursor = Math.min(cursor, apps.size() - 1);
		for (int i = 0; i < apps.size(); i++) {
			boolean docked = i >= apps.size() - 2;
			int x = docked ? 36 + (i - apps.size() + 2) * 64 : 18 + i % 3 * 52, y = docked ? 260 : 29 + i / 3 * 56;
			HITS.add(new Hit(new java.awt.Rectangle(x, y, 44, docked ? 44 : 58), i));
			if (i == cursor) {
				RING_X.target = x;
				RING_Y.target = y;
			}
		}
		if (snapRing) {
			RING_X.snap(RING_X.target);
			RING_Y.snap(RING_Y.target);
			snapRing = false;
		}
		// The selection ring glides from one app to the next.
		double ringX = RING_X.update(dt), ringY = RING_Y.update(dt), breathe = 0;
		g.setColor(new Color(255, 255, 255, 220));
		g.setStroke(new java.awt.BasicStroke(1.5f));
		g.draw(new java.awt.geom.RoundRectangle2D.Double(ringX - 4 - breathe, ringY - 6 - breathe, 52 + breathe * 2, 52 + breathe * 2, 18, 18));
		for (int i = 0; i < apps.size(); i++) {
			boolean docked = i >= apps.size() - 2;
			int x = docked ? 36 + (i - apps.size() + 2) * 64 : 18 + i % 3 * 52, y = docked ? 260 : 29 + i / 3 * 56;
			double up = lift(i), in = Anim.pop((now - bootAt - 0.06 - i * 0.04) / 0.32);
			if (in <= 0) continue;
			double size = in * (1 + 0.13 * up - 0.18 * pressed(i));
			Graphics2D a = (Graphics2D) g.create();
			a.translate(x + 22, y + 22 - 2 * up);
			a.scale(size, size);
			a.translate(-x - 22, -y - 22);
			a.setColor(new Color(0, 0, 0, (int) (70 * Anim.clamp(up))));
			Ui.fillRoundRect(a, x + 1, y + 5, 44, 44, 14, 14);
			a.setPaint(new java.awt.GradientPaint(x, y, apps.get(i).color().brighter(), x, y + 44, apps.get(i).color()));
			Ui.fillRoundRect(a, x, y, 44, 44, 14, 14);
			a.setColor(Color.WHITE);
			a.clip(new java.awt.geom.Rectangle2D.Float(x, y, 44, 44));
			a.setColor(Color.WHITE);
			icon(a, apps.get(i).label(), x, y);
			a.dispose();
			if (apps.get(i).label().equals("Messages") && Messages.unread() > 0) {
				g.setColor(new Color(0xFF3B30));
				Ui.fillOval(g, x + 34, y - 4, 15, 15);
				g.setColor(Color.WHITE);
				g.setFont(Ui.font(Font.BOLD, 9));
				String count = String.valueOf(Math.min(99, Messages.unread()));
				g.drawString(count, x + 41 - g.getFontMetrics().stringWidth(count) / 2, y + 7);
			}
			if (!docked) {
				g.setFont(Ui.font(i == cursor ? Font.BOLD : Font.PLAIN, 9));
				g.setColor(new Color(255, 255, 255, (int) (255 * Anim.clamp(in))));
				g.drawString(apps.get(i).label(), x + 22 - g.getFontMetrics().stringWidth(apps.get(i).label()) / 2, y + 53);
			}
		}
	}

	private static void icon(Graphics2D g, String name, int x, int y) {
		g.setStroke(new java.awt.BasicStroke(5, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		switch (name) {
			case "Phone" -> {
				// A handset: a curved grip with a block at each end.
				Graphics2D h = (Graphics2D) g.create();
				h.translate(x + 22, y + 22);
				h.rotate(-Math.PI / 4);
				h.setStroke(new java.awt.BasicStroke(6, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
				h.draw(new java.awt.geom.QuadCurve2D.Float(-11, -1, 0, 10, 11, -1));
				h.fill(new java.awt.geom.RoundRectangle2D.Float(-17, -8, 11, 11, 5, 5));
				h.fill(new java.awt.geom.RoundRectangle2D.Float(6, -8, 11, 11, 5, 5));
				h.dispose();
			}
			case "Google" -> {
				// A magnifying glass.
				g.drawOval(x + 10, y + 10, 18, 18);
				g.drawLine(x + 26, y + 26, x + 34, y + 34);
			}
			case "Contacts" -> {
				Ui.fillOval(g, x + 15, y + 8, 14, 14);
				g.fillArc(x + 9, y + 24, 26, 24, 0, 180);
			}
			case "FaceTime" -> {
				Ui.fillRoundRect(g, x + 8, y + 14, 20, 16, 6, 6);
				g.fillPolygon(new int[] {x + 30, x + 37, x + 37}, new int[] {y + 22, y + 15, y + 29}, 3);
			}
			case "Spotify" -> {
				// Headphones.
				g.setStroke(new java.awt.BasicStroke(4, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
				g.drawArc(x + 10, y + 9, 24, 26, 0, 180);
				Ui.fillRoundRect(g, x + 7, y + 21, 9, 15, 6, 6);
				Ui.fillRoundRect(g, x + 28, y + 21, 9, 15, 6, 6);
			}
			case "Camera" -> {
				Ui.fillRoundRect(g, x + 8, y + 14, 28, 20, 6, 6);
				g.fillRect(x + 16, y + 10, 12, 5);
				g.setColor(new Color(0x48484A));
				Ui.fillOval(g, x + 15, y + 17, 14, 14);
				g.setColor(Color.WHITE);
			}
			case "Photos" -> {
				Ui.fillOval(g, x + 26, y + 9, 9, 9);
				g.fillPolygon(new int[] {x + 7, x + 18, x + 25, x + 30, x + 37}, new int[] {y + 35, y + 18, y + 29, y + 24, y + 35}, 5);
			}
			case "Flappy" -> {
				Ui.fillOval(g, x + 10, y + 14, 20, 16);
				g.fillPolygon(new int[] {x + 29, x + 37, x + 29}, new int[] {y + 18, y + 22, y + 26}, 3);
			}
			case "Tetris" -> {
				for (int[] c : new int[][] {{0, 0}, {1, 0}, {2, 0}, {1, 1}}) g.fillRect(x + 8 + c[0] * 10, y + 13 + c[1] * 10, 8, 8);
			}
			case "Chess" -> Chess.piece(g, 'N', x + 22, y + 22, 34);
			case "Snake" -> g.drawPolyline(new int[] {x + 10, x + 20, x + 20, x + 33, x + 33}, new int[] {y + 31, y + 31, y + 16, y + 16, y + 25}, 5);
			case "YouTube" -> g.fillPolygon(new int[] {x + 16, x + 32, x + 16}, new int[] {y + 12, y + 22, y + 32}, 3);
			case "Settings" -> {
				// A solid cog.
				var cog = new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Float(x + 11, y + 11, 22, 22));
				for (int i = 0; i < 8; i++) {
					var tooth = new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Float(x + 19, y + 6, 6, 9, 2, 2));
					tooth.transform(java.awt.geom.AffineTransform.getRotateInstance(i * Math.PI / 4, x + 22, y + 22));
					cog.add(tooth);
				}
				cog.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Float(x + 17, y + 17, 10, 10)));
				g.fill(cog);
			}
			default -> {
				Ui.fillOval(g, x + 8, y + 10, 28, 21);
				g.fillPolygon(new int[] {x + 12, x + 10, x + 21}, new int[] {y + 25, y + 36, y + 29}, 3);
			}
		}
		g.setStroke(new java.awt.BasicStroke(1));
	}

	// The sliders in Settings. True if the press started on one.
	static boolean slide(double x, double y) {
		Volume.dragging = -1;
		if (on("Volume")) {
			for (int kind = 0; kind < 2; kind++) {
				if (Volume.SLIDERS[kind] != null && Volume.SLIDERS[kind].contains(x, y)) Volume.dragging = kind;
			}
			if (Volume.dragging < 0) return false;
		} else if (!on("Settings") || Screens.slider == null || !Screens.slider.contains(x, y)) return false;
		drag(x);
		return true;
	}

	static void drag(double x) {
		if (Volume.dragging >= 0) Volume.set(Volume.dragging, (int) Math.round((x - 20) / 140 * Volume.MOST / 5) * 5);
		else Config.setSize(Config.MIN_SIZE + (x - 20) / 140 * (100 - Config.MIN_SIZE));
		poke();
	}

	// Left and right arrows move a slider while it is selected.
	static boolean nudge(int by) {
		if (!on("Settings") && !on("Volume")) return false;
		var rows = rows();
		if (cursor < 0 || cursor >= rows.size()) return false;
		String label = rows.get(cursor).label();
		if (on("Volume") && Volume.kind(label) >= 0) {
			int kind = Volume.kind(label);
			Volume.set(kind, Volume.get(Volume.target, kind) + by * 10);
			Volume.save();
		} else if (on("Settings") && label.equals("Phone size")) {
			Config.setSize(Config.size + by * 5);
			Config.saveSize();
		} else return false;
		poke();
		return true;
	}

	public static boolean click(double x, double y) {
		if (OPEN.value < 0.9) return false;
		poke();
		for (Hit hit : List.copyOf(HITS)) {
			if (!hit.area().contains(x, y)) continue;
			if (hit.row() == RETURN) {
				minimized = false;
				callChat = false;
				return true;
			}
			if (hit.row() == HOME_BAR) {
				if (!callUp()) go("Home");
				else if (callChat) callChat = false;
				else if (Soundboard.open) Soundboard.open = false;
				else if (Call.state != Call.State.RINGING) leaveCallScreen();
				return true;
			}
			if (hit.row() == TOP_BAR || hit.row() == BANNER) {
				if (callUp() && (hit.row() == TOP_BAR || Call.state == Call.State.RINGING)) continue;
				if (hit.row() == TOP_BAR) go("Notifications");
				else if (Notify.banner() != null) {
					var note = Notify.banner();
					if (callUp()) leaveCallScreen();
					openNote(note.chat());
				}
				return true;
			}
			var rows = rows();
			if (hit.row() >= 0 && hit.row() < rows.size()) {
				cursor = hit.row();
				tap(hit, x, y);
				rows.get(cursor).action().run();
				return true;
			}
		}
		return false;
	}

	private static void paint() {
		boolean home = app.equals("Home") && !callUp() && !ended();
		String next = callUp() ? "call " + Call.state + (callChat ? " chat" : Soundboard.open ? " sounds" : "") : ended() ? "call ended" : app;
		if (on("Chat") && Minecraft.getInstance().gui.screen() instanceof PhoneScreen) Messages.read(selected);
		if (!next.equals(view)) {
			boolean first = view.isEmpty();
			// Keep a picture of the old screen to animate away from.
			Graphics2D keep = OLD.createGraphics();
			keep.setComposite(AlphaComposite.Src);
			keep.drawImage(SCREEN, 0, 0, null);
			keep.dispose();
			sliding = !first && !view.equals("Home") && !next.equals("Home") && !next.startsWith("call") && !view.startsWith("call");
			if (next.startsWith("call") || view.startsWith("call")) {
				originX = W / 2.0;
				originY = 90;
			}
			view = next;
			// Enter should do the obvious thing on a new call screen: answer, or mute.
			if (next.startsWith("call")) cursor = Call.state == Call.State.RINGING && !callChat ? 1 : 0;
			viewAt = first ? now - 1 : now;
			LIFT.clear();
			snapRing = true;
		}
		HITS.clear();
		Graphics2D s = pen(SCREEN);
		if (home) paintHome(s);
		else paintApp(s);
		s.dispose();

		Graphics2D g = pen(OUT);
		g.setComposite(AlphaComposite.Clear);
		g.fillRect(0, 0, W, H);
		g.setComposite(AlphaComposite.SrcOver);
		// A new case color blends in.
		Color goal = new Color(Skin.caseColor);
		if (caseShade == null) caseShade = goal;
		else if (!caseShade.equals(goal)) caseShade = blend(caseShade, goal, Math.min(1, dt * 9));
		g.setColor(caseShade);
		int outer = Ui.corner(40, 8), inner = Ui.corner(30, 4);
		Ui.fillRoundRect(g, 0, 0, W, H, outer, outer);
		// A thin shine, so a black case still has an edge.
		g.setColor(new Color(255, 255, 255, 55));
		Ui.drawRoundRect(g, 1, 1, W - 3, H - 3, outer - 2, outer - 2);
		g.setColor(Color.BLACK);
		Ui.fillRoundRect(g, 7, 7, W - 14, H - 14, inner + 2, inner + 2);

		Graphics2D c = (Graphics2D) g.create();
		c.clip(new java.awt.geom.Rectangle2D.Float(8, 8, W - 16, H - 16));
		double t = Anim.easeOut((now - viewAt) / 0.18);
		if (t >= 1) c.drawImage(SCREEN, 0, 0, W, H, null);
		else if (sliding) {
			c.drawImage(OLD, (int) (-W * 0.35 * t), 0, W, H, null);
			c.drawImage(SCREEN, (int) (W * (1 - t)), 0, W, H, null);
		} else if (next.equals("Home")) {
			// The app shrinks back into its icon.
			c.drawImage(SCREEN, 0, 0, W, H, null);
			zoom(c, OLD, 1 - t, 1 - t * t);
		} else {
			// The app grows out of its icon.
			c.drawImage(OLD, 0, 0, W, H, null);
			zoom(c, SCREEN, t, t * 1.6);
		}
		c.dispose();
		// Round off the screen's corners by painting the case back over them.
		var corners = new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Float(7, 7, W - 14, H - 14));
		corners.subtract(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Float(8, 8, W - 16, H - 16, inner, inner)));
		g.setColor(caseShade);
		g.fill(corners);
		g.setColor(Color.BLACK);
		g.setStroke(new java.awt.BasicStroke(1.6f));
		g.draw(new java.awt.geom.RoundRectangle2D.Float(8, 8, W - 16, H - 16, inner, inner));
		g.setStroke(new java.awt.BasicStroke(1));

		paintStatus(g);
		if (Notify.banner() != null) {
			int y = (int) Math.round(-44 + 70 * Notify.slide());
			Screens.note(g, Notify.banner(), y, false);
			// Ahead of everything, so it can be tapped.
			HITS.add(0, new Hit(new java.awt.Rectangle(9, Math.max(0, y), 162, 40), BANNER));
		}
		// The home bar.
		g.setColor(new Color(255, 255, 255, 200));
		Ui.fillRoundRect(g, 63, 307, 54, 4, 4, 4);
		HITS.add(new Hit(new java.awt.Rectangle(55, 300, 70, 13), HOME_BAR));
		double ripple = (now - tapAt) / 0.35;
		if (ripple < 1) {
			double radius = 6 + 26 * Anim.easeOut(ripple);
			g.setColor(new Color(255, 255, 255, (int) (110 * (1 - Anim.clamp(ripple)))));
			g.fill(new java.awt.geom.Ellipse2D.Double(tapX - radius, tapY - radius, radius * 2, radius * 2));
		}
		double asleep = 1 - Anim.clamp((now - bootAt - 0.05) / 0.3);
		if (asleep > 0) {
			g.setColor(new Color(0, 0, 0, (int) (255 * asleep)));
			Ui.fillRoundRect(g, 8, 8, W - 16, H - 16, inner, inner);
		}
		finish(g);
	}

	private static void zoom(Graphics2D g, BufferedImage picture, double size, double alpha) {
		Graphics2D z = (Graphics2D) g.create();
		double s = 0.15 + 0.85 * size;
		z.translate(originX + (W / 2.0 - originX) * size, originY + (H / 2.0 - originY) * size);
		z.scale(s, s);
		z.translate(-W / 2.0, -H / 2.0);
		fade(z, alpha);
		z.clip(new java.awt.geom.Rectangle2D.Float(8, 8, W - 16, H - 16));
		z.drawImage(picture, 0, 0, W, H, null);
		z.dispose();
	}

	private static Color blend(Color from, Color to, double amount) {
		int[] a = {from.getRed(), from.getGreen(), from.getBlue()}, b = {to.getRed(), to.getGreen(), to.getBlue()};
		for (int i = 0; i < 3; i++) {
			// Always move at least one step, so the color really arrives.
			int step = (int) Math.round((b[i] - a[i]) * amount);
			a[i] += step != 0 ? step : Integer.signum(b[i] - a[i]);
		}
		return new Color(a[0], a[1], a[2]);
	}

	// The clock, signal, battery and the black pill, which hides during FaceTime.
	private static void paintStatus(Graphics2D g) {
		boolean call = callUp();
		ISLAND.target = call ? 60 : 50;
		int width = (int) Math.round(ISLAND.update(dt));
		if (!Config.blocky && (!filming() || minimized)) {
			g.setColor(Color.BLACK);
			Ui.fillRoundRect(g, (W - width) / 2, 9, width, 14, 14, 14);
			if (call && width > 54) {
				g.setColor(new Color(48, 209, 88, (int) (170 + 85 * Math.sin(now * 5))));
				Ui.fillOval(g, (W - width) / 2 + 5, 13, 6, 6);
			}
		}
		Color ink = Color.WHITE;
		g.setColor(ink);
		g.setFont(Ui.font(Font.BOLD, 11));
		g.drawString(java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("H:mm")), 18, 21);
		for (int i = 0; i < 4; i++) g.fillRect(120 + i * 3, 19 - i * 2, 2, 2 + i * 2);
		g.drawArc(134, 14, 10, 10, 45, 90);
		g.fillArc(136, 16, 6, 6, 45, 90);
		if (!Notify.LIST.isEmpty()) {
			g.setColor(new Color(0x0A84FF));
			Ui.fillOval(g, 49, 13, 6, 6);
			g.setColor(ink);
		}
		hit(8, 6, 164, 20, TOP_BAR);
		if (minimized && Call.state != Call.State.IDLE) {
			// A green pill that takes you back to the call.
			g.setColor(new Color(0x248A3D));
			Ui.fillRoundRect(g, 56, 9, 62, 15, 15, 15);
			g.setColor(Color.WHITE);
			g.setFont(Ui.font(Font.BOLD, 8));
			long seconds = (System.currentTimeMillis() - Call.startedAt) / 1000;
			center(g, Call.state == Call.State.TALKING ? String.format("Call %d:%02d", seconds / 60, seconds % 60) : "Calling...", 20);
			HITS.add(0, new Hit(new java.awt.Rectangle(54, 6, 66, 21), RETURN));
			g.setColor(ink);
		}
		Ui.drawRoundRect(g, 148, 13, 16, 8, 3, 3);
		g.fillRect(150, 15, 11, 5);
		g.fillRect(165, 15, 2, 4);
	}

	// Any screen other than the home screen.
	private static void paintApp(Graphics2D g) {
		if (ended()) {
			paintEnded(g);
			return;
		}
		if (callUp() && !callChat && Soundboard.open) {
			var rows = rows();
			cursor = Math.max(0, Math.min(cursor, rows.size() - 1));
			Soundboard.paint(g, rows);
			return;
		}
		if (callUp() && !callChat) {
			paintCall(g);
			return;
		}
		if (chatting()) {
			rows();
			var chat = Messages.get(callChat ? Call.chatId() : selected);
			Screens.thread(g, chat, callChat ? Call.peer : chat == null ? "" : chat.name, typed);
			return;
		}
		if (Screens.custom(app)) {
			var rows = rows();
			cursor = Math.max(0, Math.min(cursor, rows.size() - 1));
			Screens.paint(g, app, rows);
			return;
		}
		if (app.equals("Chess") && Chess.open != null) {
			var rows = rows();
			cursor = Math.max(0, Math.min(cursor, rows.size() - 1));
			Chess.paint(g, rows);
			return;
		}
		g.setColor(Color.BLACK);
		g.fillRect(0, 0, W, H);
		int back = rows().size() - 1;
		String where = app.equals("AddMember") ? "\u2039 Back" : "\u2039 Home";
		g.setFont(Ui.font(Font.PLAIN, 10));
		int wide = g.getFontMetrics().stringWidth(where) + 10;
		if (cursor == back) {
			g.setColor(new Color(0x1C1C1E));
			Ui.fillRoundRect(g, 8, 28, wide, 16, 10, 10);
		}
		g.setColor(BLUE);
		g.drawString(where, 13, 40);
		hit(8, 28, wide, 18, back);
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.BOLD, 13));
		String title = app.equals("Case") ? "Case color" : app.equals("AddMember") ? "Add member" : app;
		center(g, title, 41);
		g.setFont(Ui.font(Font.PLAIN, 13));
		if (app.equals("Spotify")) {
			paintSpotify(g);
			return;
		}
		if (app.equals("Camera")) Apps.paintCamera(g);
		else if (app.equals("Photos")) Apps.paintPhotos(g);
		else if (app.equals("Snake")) Apps.paintSnake(g);
		else if (app.equals("Flappy")) Apps.paintFlappy(g);
		else if (app.equals("Tetris")) Tetris.paint(g);
		else if (app.equals("YouTube")) paintYouTube(g);
		else if (app.equals("Browser")) paintBrowser(g);
		g.setFont(Ui.font(Font.PLAIN, 11));
		paintRows(g);
	}

	private static void paintEnded(Graphics2D g) {
		var rows = rows();
		g.setColor(new Color(0x15151A));
		g.fillRect(0, 0, W, H);
		Screens.avatar(g, endedName, !endedGroup.isEmpty(), 60, 54, 60);
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.BOLD, 16));
		center(g, Screens.shortName(endedName), 138);
		center(g, "Call ended", 164);
		g.setFont(Ui.font(Font.PLAIN, 10));
		String length = endedSeconds < 0 ? "Not answered" : String.format("%d:%02d", endedSeconds / 60, endedSeconds % 60);
		center(g, (endedVideo ? "FaceTime  " : "Voice call  ") + length, 180);
		for (int i = 0; i < rows.size(); i++) {
			int y = 236 + i * 30;
			g.setColor(cursor == i ? rows.get(i).color().brighter() : rows.get(i).color());
			Ui.fillRoundRect(g, 20, y, 140, 24, 12, 12);
			g.setColor(Color.WHITE);
			g.setFont(Ui.font(Font.BOLD, 11));
			center(g, rows.get(i).label(), y + 16);
			hit(20, y, 140, 24, i);
		}
	}

	// Everyone in the group, you included, while it is ringing.
	private static void paintGroupRinging(Graphics2D g) {
		var people = new ArrayList<>(Call.MEMBERS);
		people.add(Messages.me());
		g.setPaint(new java.awt.GradientPaint(0, 0, new Color(0x2C2C34), 0, H, new Color(0x0C0C10)));
		g.fillRect(0, 0, W, H);
		int columns = people.size() <= 4 ? 2 : 3, lines = (people.size() + columns - 1) / columns;
		int size = people.size() <= 4 ? 46 : 36, across = people.size() <= 4 ? 68 : 52, down = size + 18;
		int top = 148 - lines * down / 2;
		for (int i = 0; i < people.size(); i++) {
			// A short last row is centred.
			int inRow = Math.min(columns, people.size() - i / columns * columns);
			int cx = 90 - (inRow - 1) * across / 2 + i % columns * across, y = top + i / columns * down;
			double p = (now * 0.7 + i * 0.13) % 1;
			int r = size / 2 + (int) (7 * p);
			g.setColor(new Color(255, 255, 255, (int) (110 * (1 - p))));
			Ui.drawOval(g, cx - r, y + size / 2 - r, r * 2, r * 2);
			Screens.avatar(g, people.get(i), false, cx - size / 2, y, size);
			g.setColor(Color.WHITE);
			g.setFont(Ui.font(Font.PLAIN, 7));
			String name = people.get(i).equals(Messages.me()) ? "You" : people.get(i);
			if (name.length() > 11) name = name.substring(0, 10) + "\u2026";
			g.drawString(name, cx - g.getFontMetrics().stringWidth(name) / 2, y + size + 11);
		}
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.BOLD, 14));
		center(g, Screens.shortName(Call.peer), 46);
		g.setFont(Ui.font(Font.PLAIN, 10));
		String status = Call.state == Call.State.CALLING ? "calling" : Call.video ? "group FaceTime" : "group call";
		center(g, status + "...".substring(0, (int) (now * 3) % 4), 60);
		paintButtons(g);
	}

	// Your own camera in the corner.
	private static void paintSelf(Graphics2D g) {
		var mine = Skins.get(Messages.me());
		if (Video.self != null) {
			Ui.picture(g, Video.self, 124, 36, 42, 70, Ui.corner(10, 2), SHARP);
			g.setColor(new Color(255, 255, 255, 110));
			Ui.drawRoundRect(g, 124, 36, 42, 70, Ui.corner(10, 2), Ui.corner(10, 2));
		} else if (mine != null) {
			g.setColor(new Color(0x6FA8DC));
			Ui.fillRoundRect(g, 124, 36, 42, 70, 10, 10);
			Skins.figure(g, mine, 129, 40, 2);
		}
	}

	// One tile for each person who has joined. On FaceTime the tiles fill the screen, like a one to one call.
	private static void paintGroup(Graphics2D g) {
		if (Call.state != Call.State.TALKING) {
			paintGroupRinging(g);
			return;
		}
		g.setColor(new Color(0x15151A));
		g.fillRect(0, 0, W, H);
		var people = List.copyOf(Call.PARTY);
		int columns = people.size() > 2 ? 2 : 1, lines = Math.max(1, (people.size() + columns - 1) / columns);
		int left = Call.video ? 8 : 12, top = Call.video ? 8 : 70;
		int w = (W - left * 2) / columns, h = (Call.video ? H - 16 : 108) / lines;
		for (int i = 0; i < people.size(); i++) {
			String name = people.get(i);
			int x = left + i % columns * w, y = top + i / columns * h;
			// An odd one out takes the whole row.
			int wide = columns == 2 && i == people.size() - 1 && i % 2 == 0 ? w * 2 : w;
			var tile = new java.awt.geom.Rectangle2D.Float(x, y, wide - 1, h - 1);
			var face = Call.video ? Call.FACES.get(name) : null;
			if (face != null) cover(g, face, tile, x, y, wide - 1, h - 1);
			else {
				g.setColor(new Color(0x3A3A40));
				g.fill(tile);
				int size = Math.min(48, Math.min(wide, h) / 2);
				// The bottom tiles sit behind the buttons, so lift their photos.
				int lift = Call.video && y + h > 260 ? Math.min(32, (h - size) / 2) : 0;
				Screens.avatar(g, name, false, x + (wide - size) / 2, y + (h - size) / 2 - lift, size);
			}
			g.setColor(Color.WHITE);
			g.setFont(Ui.font(Font.PLAIN, 7));
			// Keep names clear of the buttons.
			g.drawString(name, x + 6, Call.video ? Math.min(y + h - 6, 186) : y + h - 6);
		}
		if (Call.video) {
			g.setPaint(new java.awt.GradientPaint(0, 8, new Color(0, 0, 0, 140), 0, 100, new Color(0, 0, 0, 0)));
			g.fillRect(0, 0, W, 100);
			g.setPaint(new java.awt.GradientPaint(0, 190, new Color(0, 0, 0, 0), 0, H, new Color(0, 0, 0, 170)));
			g.fillRect(0, 190, W, H - 190);
			paintSelf(g);
		}
		g.setColor(Color.WHITE);
		int size = 13;
		do g.setFont(Ui.font(Font.BOLD, size--));
		while (size > 7 && g.getFontMetrics().stringWidth(Call.peer) > (Call.video ? 66 : 156));
		center(g, Screens.shortName(Call.peer), 46);
		g.setFont(Ui.font(Font.PLAIN, 10));
		long seconds = (System.currentTimeMillis() - Call.startedAt) / 1000;
		center(g, String.format("%02d:%02d", seconds / 60, seconds % 60), 60);
		paintButtons(g);
	}

	private static void paintCall(Graphics2D g) {
		if (Call.group()) {
			paintGroup(g);
			return;
		}
		boolean talking = Call.state == Call.State.TALKING, picture = talking && Call.video && Video.hasFrame;
		if (picture) {
			if (!hadVideo) videoAt = now;
		}
		hadVideo = picture;
		g.setPaint(new java.awt.GradientPaint(0, 0, new Color(0x2C2C34), 0, H, new Color(0x0C0C10)));
		g.fillRect(0, 0, W, H);
		if (picture) {
			Graphics2D v = (Graphics2D) g.create();
			fade(v, (now - videoAt) / 0.4);
			cover(v, Video.last, new java.awt.Rectangle(8, 8, W - 16, H - 16), 8, 8, W - 16, H - 16);
			v.dispose();
			// Darken the top and bottom so the writing stays readable.
			g.setPaint(new java.awt.GradientPaint(0, 8, new Color(0, 0, 0, 130), 0, 100, new Color(0, 0, 0, 0)));
			g.fillRect(0, 0, W, 100);
			g.setPaint(new java.awt.GradientPaint(0, 180, new Color(0, 0, 0, 0), 0, H, new Color(0, 0, 0, 150)));
			g.fillRect(0, 180, W, H - 180);
		} else paintAvatar(g, talking);
		if (talking && Call.video) paintSelf(g);
		g.setColor(Color.WHITE);
		// Long names shrink so they do not run under your own picture.
		int size = 15;
		do g.setFont(Ui.font(Font.BOLD, size--));
		while (size > 7 && g.getFontMetrics().stringWidth(Call.peer) > (Call.video && talking ? 66 : 156));
		boolean corner = talking && Call.video;
		if (corner) g.drawString(Call.peer, 16, 50);
		else center(g, Call.peer, 50);
		g.setFont(Ui.font(Font.PLAIN, 11));
		long seconds = (System.currentTimeMillis() - Call.startedAt) / 1000;
		String status = talking ? String.format("%02d:%02d", seconds / 60, seconds % 60)
				: (Call.state == Call.State.CALLING ? "calling" : "incoming call") + "...".substring(0, (int) (now * 3) % 4);
		if (corner) g.drawString(status, 16, 64);
		else center(g, status, 64);
		paintButtons(g);
	}

	private static void paintAvatar(Graphics2D g, boolean talking) {
		var skin = Skins.get(Call.peer);
		if (talking && Call.video && skin != null) {
			Skins.figure(g, skin, 42, 80 + (int) Math.round(Math.sin(now * 2) * 2), 6);
			return;
		}
		// The blocky style shows just the square head.
		if (Config.blocky && Avatars.draw(g, Call.peer, 64, 102, 52)) {
			if (talking && !Call.video) bars(g, !Call.muted, 176, 16);
			return;
		}
		if (!talking) {
			// Rings spread out from the caller while connecting.
			for (int i = 0; i < 3; i++) {
				double p = (now * 0.7 + i / 3.0) % 1;
				int r = 26 + (int) (30 * p);
				g.setColor(new Color(255, 255, 255, (int) (110 * (1 - p))));
				Ui.drawOval(g, 90 - r, 128 - r, r * 2, r * 2);
			}
		}
		int r = 26 + (int) Math.round(Math.sin(now * (talking ? 2 : 6)) * 1.5);
		g.setColor(new Color(0x636366));
		Ui.fillOval(g, 90 - r, 128 - r, r * 2, r * 2);
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.BOLD, 24));
		if (!Avatars.draw(g, Call.peer, 90 - r, 128 - r, r * 2) && !Call.peer.isEmpty()) center(g, Call.peer.substring(0, 1).toUpperCase(), 137);
		if (talking && !Call.video) bars(g, !Call.muted, 176, 16);
	}

	// The round call buttons.
	private static void paintButtons(Graphics2D g) {
		var rows = rows();
		cursor = Math.max(0, Math.min(cursor, rows.size() - 1));
		if (Call.state == Call.State.TALKING) {
			paintTalking(g, rows);
			return;
		}
		// While calling out, everything but end sits in the upper line.
		int round = Call.state == Call.State.RINGING ? 0 : rows.size() - 1;
		g.setFont(Ui.font(Font.PLAIN, 7));
		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);
			boolean small = i < round;
			// Small buttons sit in a line; accept, decline and end are big.
			int x = small ? 90 - (round - 1) * 27 / 2 + i * 27 : Call.state == Call.State.RINGING ? 50 + i * 80 : 90;
			button(g, i, row, x, small ? 232 : 276, small ? 11 : 17, true);
		}
	}

	// Laid out like a phone: a bar of buttons for FaceTime, a grid for voice calls.
	private static void paintTalking(Graphics2D g, List<Row> rows) {
		g.setFont(Ui.font(Font.PLAIN, 7));
		if (!Call.video) {
			for (int i = 0; i < rows.size() - 1; i++) button(g, i, rows.get(i), 45 + i % 3 * 45, 200 + i / 3 * 38, 13, true);
			button(g, rows.size() - 1, rows.get(rows.size() - 1), 90, 282, 15, false);
			return;
		}
		int top = more ? 192 : 236;
		g.setColor(new Color(28, 28, 32, 185));
		Ui.fillRoundRect(g, 11, top, 158, 297 - top, 24, 24);
		if (more) {
			// A grab line, as on a sheet that has been pulled up.
			g.setColor(new Color(255, 255, 255, 90));
			Ui.fillRoundRect(g, 78, top + 4, 24, 3, 3, 3);
		}
		int extras = 0;
		for (int i = 0; i < rows.size(); i++) {
			String label = rows.get(i).label();
			int place = List.of("mute", "camera", "flip", "more", "end").indexOf(label);
			if (place >= 0) button(g, i, rows.get(i), 28 + place * 31, 262, 12, true);
			else button(g, i, rows.get(i), 36 + extras++ * 36, 216, 12, true);
		}
	}

	private static void button(Graphics2D g, int i, Row row, int x, int y, int radius, boolean named) {
		HITS.add(new Hit(new java.awt.Rectangle(x - radius - 2, y - radius - 2, radius * 2 + 4, radius * 2 + 4), i));
		double up = lift(i), in = Anim.pop((now - viewAt - i * 0.04) / 0.3);
		if (in <= 0) return;
		double size = in * (1 + 0.14 * up - 0.18 * pressed(i));
		Graphics2D b = (Graphics2D) g.create();
		b.translate(x, y);
		b.scale(size, size);
		boolean lit = row.color() == LIT;
		Color color = lit ? LIT : row.color() == GLASS ? new Color(140, 140, 148, 150) : row.color();
		b.setColor(color);
		Ui.fillOval(b, -radius, -radius, radius * 2, radius * 2);
		if (i == cursor) {
			b.setColor(Color.WHITE);
			Ui.drawOval(b, -radius - 2, -radius - 2, radius * 2 + 4, radius * 2 + 4);
		}
		b.setColor(lit ? new Color(0x1C1C1E) : Color.WHITE);
		callIcon(b, row.label());
		b.dispose();
		g.setColor(Color.WHITE);
		if (named) g.drawString(row.label(), x - g.getFontMetrics().stringWidth(row.label()) / 2, y + radius + 10);
	}

	// Drawn around the middle of the button.
	private static void callIcon(Graphics2D g, String name) {
		g.setStroke(new java.awt.BasicStroke(1.8f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		switch (name) {
			case "mute" -> {
				Ui.fillRoundRect(g, -3, -8, 6, 11, 6, 6);
				g.drawArc(-5, -6, 10, 11, 180, 180);
				g.drawLine(0, 5, 0, 8);
				if (Call.muted) g.drawLine(-7, -7, 7, 7);
			}
			case "speaker" -> {
				g.fillPolygon(new int[] {-7, -3, 1, 1, -3, -7}, new int[] {-3, -3, -7, 7, 3, 3}, 6);
				g.drawArc(-1, -4, 6, 8, -60, 120);
				g.drawArc(-1, -7, 10, 14, -60, 120);
			}
			case "camera", "flip" -> {
				Ui.drawRoundRect(g, -8, -5, 16, 11, 4, 4);
				g.fillRect(-3, -7, 6, 2);
				if (name.equals("flip")) g.drawArc(-4, -3, 8, 7, 40, 280);
				else Ui.fillOval(g, -3, -2, 6, 6);
			}
			case "more" -> {
				for (int dot = -1; dot <= 1; dot++) Ui.fillOval(g, dot * 6 - 2, -2, 4, 4);
			}
			case "sounds" -> {
				Ui.fillOval(g, -6, 2, 6, 5);
				g.drawLine(0, 4, 0, -7);
				g.drawLine(0, -7, 6, -4);
			}
			case "message" -> {
				Ui.fillOval(g, -8, -7, 16, 12);
				g.fillPolygon(new int[] {-5, -7, 0}, new int[] {2, 8, 4}, 3);
			}
			case "home" -> {
				g.fillPolygon(new int[] {-8, 0, 8}, new int[] {-1, -8, -1}, 3);
				g.fillRect(-5, -1, 10, 8);
			}
			default -> {
				// A handset: lying flat to hang up, tilted to answer.
				if (name.equals("accept")) g.rotate(-Math.PI * 0.75);
				g.setStroke(new java.awt.BasicStroke(5, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
				g.drawArc(-10, -3, 20, 13, 30, 120);
			}
		}
	}

	// Bouncing sound bars. They are decoration and do not measure the audio.
	private static void bars(Graphics2D g, boolean moving, int bottom, int tall) {
		for (int i = 0; i < 9; i++) {
			int height = moving ? 4 + (int) (tall * Math.abs(Math.sin(now * (3 + i % 4) + i * 1.7))) : 3;
			Ui.fillRoundRect(g, 59 + i * 7, bottom - height, 4, height, 3, 3);
		}
	}

	private static void paintSpotify(Graphics2D g) {
		boolean playing = Spotify.song.contains(" - ");
		var art = Spotify.art;
		if (art != null) Ui.picture(g, art, 28, 50, 124, 124, 14, SHARP);
		else {
			g.setColor(new Color(0x282828));
			Ui.fillRoundRect(g, 28, 50, 124, 124, 14, 14);
			g.setColor(new Color(0x1DB954));
			Ui.fillOval(g, 70, 122, 22, 17);
			g.fillRect(87, 88, 6, 43);
			g.fillRect(87, 88, 24, 10);
		}
		// The window title is "Artist - Song".
		String[] part = Spotify.track.split(" - ", 2);
		String song = part.length == 2 ? part[1] : "Open Spotify";
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.BOLD, 13));
		marquee(g, song, 194);
		g.setColor(new Color(0xB3B3B3));
		g.setFont(Ui.font(Font.PLAIN, 9));
		if (part.length == 2) marquee(g, part[0], 208);
		g.setColor(new Color(0x1DB954));
		bars(g, playing, 228, 10);
		// Previous, play or pause, next.
		var rows = rows();
		cursor = Math.max(0, Math.min(cursor, rows.size() - 1));
		for (int i = 0; i < 3; i++) {
			int x = 45 + i * 45, y = 262, radius = i == 1 ? 20 : 15;
			double size = 1 + 0.1 * lift(i) - 0.15 * pressed(i);
			Graphics2D b = (Graphics2D) g.create();
			b.translate(x, y);
			b.scale(size, size);
			if (i == 1 || cursor == i) {
				b.setColor(i == 1 ? Color.WHITE : new Color(255, 255, 255, 45));
				Ui.fillOval(b, -radius, -radius, radius * 2, radius * 2);
			}
			if (i == 1 && cursor == 1) {
				b.setColor(new Color(0x1DB954));
				b.setStroke(new java.awt.BasicStroke(2));
				Ui.drawOval(b, -radius - 3, -radius - 3, radius * 2 + 6, radius * 2 + 6);
			}
			if (i == 1) {
				b.setColor(Color.BLACK);
				if (playing) {
					b.fillRect(-7, -8, 5, 16);
					b.fillRect(2, -8, 5, 16);
				} else b.fillPolygon(new int[] {-5, 9, -5}, new int[] {-9, 0, 9}, 3);
			} else {
				// Previous is next, mirrored.
				if (i == 0) b.scale(-1, 1);
				b.setColor(Color.WHITE);
				b.fillPolygon(new int[] {-7, 4, -7}, new int[] {-7, 0, 7}, 3);
				b.fillRect(4, -7, 3, 14);
			}
			b.dispose();
			HITS.add(new Hit(new java.awt.Rectangle(x - radius, y - radius, radius * 2, radius * 2), i));
		}
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.PLAIN, 11));
	}

	// Centred, or scrolling past if it is too long.
	private static void marquee(Graphics2D g, String text, int y) {
		g.setFont(Ui.font(g.getFont().getStyle(), g.getFont().getSize(), text));
		int width = g.getFontMetrics().stringWidth(text);
		if (width <= 156) {
			center(g, text, y);
			return;
		}
		Graphics2D m = (Graphics2D) g.create();
		m.clipRect(12, y - 12, 156, 16);
		int x = 12 - (int) (now * 30 % (width + 30));
		m.drawString(text, x, y);
		m.drawString(text, x + width + 30, y);
		m.dispose();
	}

	private static void paintYouTube(Graphics2D g) {
		if (YouTube.playing || YouTube.frame != null) {
			g.setColor(Color.BLACK);
			g.fillRect(8, 52, 164, 92);
			var frame = YouTube.frame;
			g.setColor(Color.WHITE);
			g.setFont(Ui.font(Font.PLAIN, 9));
			if (frame != null) g.drawImage(frame, 8, 52, 164, 92, null);
			else center(g, YouTube.status, 101);
			g.setFont(Ui.font(Font.BOLD, 10));
			String name = frame == null || YouTube.status.isEmpty() ? YouTube.title : YouTube.status;
			if (name != null && !name.isEmpty()) marquee(g, name, 158);
			g.setFont(Ui.font(Font.PLAIN, 12));
			return;
		}
		g.setColor(new Color(0x1C1C1E));
		Ui.fillRoundRect(g, 12, 50, 156, 20, 20, 20);
		g.setFont(Ui.font(Font.PLAIN, 10));
		String text = typed;
		while (g.getFontMetrics().stringWidth(text) > 132) text = text.substring(1);
		g.setColor(typed.isEmpty() ? Screens.GREY : Color.WHITE);
		g.drawString(typed.isEmpty() ? "Search YouTube" : text, 23, 64);
		Screens.caret(g, typed.isEmpty() ? 21 : 24 + g.getFontMetrics().stringWidth(text), 54);
		g.setColor(Screens.GREY);
		g.setFont(Ui.font(Font.PLAIN, 8));
		if (YouTube.missing) {
			center(g, "In PowerShell: winget install yt-dlp", 82);
			center(g, "then restart Minecraft", 93);
		} else center(g, YouTube.status, 82);
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.PLAIN, 11));
	}

	// The page itself is drawn over this by the phone screen.
	private static void paintBrowser(Graphics2D g) {
		g.setColor(new Color(0x111113));
		g.fillRect(Browser.X, Browser.Y, Browser.W, Browser.H);
		g.setColor(Color.WHITE);
		g.setFont(Ui.font(Font.PLAIN, 9));
		var picture = Browser.frame;
		if (picture != null) {
			Graphics2D sharp = (Graphics2D) g.create();
			sharp.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			sharp.drawImage(picture, Browser.X, Browser.Y, Browser.W, Browser.H, null);
			sharp.dispose();
		}
		else center(g, Browser.status, 150);
		g.setFont(Ui.font(Font.PLAIN, 11));
	}

	private static void paintRows(Graphics2D g) {
		var rows = rows();
		cursor = Math.max(0, Math.min(cursor, rows.size() - 1));
		// The last row is Back, already drawn at the top.
		int count = rows.size() - 1, at0 = Math.max(0, Math.min(cursor, count - 1));
		int shown = Math.min(count, app.equals("YouTube") && (YouTube.playing || YouTube.frame != null) ? 3 : 6);
		// Only scroll when the selection would leave the list, so hovering never moves it.
		if (!free) scroll = Math.max(Math.min(scroll, at0), at0 - shown + 1);
		scroll = Math.max(0, Math.min(scroll, count - shown));
		SCROLL.target = scroll;
		if (snapRing) SCROLL.snap(scroll);
		double at = SCROLL.update(dt);
		int top = H - 40 - shown * 28;
		for (int i = 0; i < shown; i++) HITS.add(new Hit(new java.awt.Rectangle(10, top + i * 28, 160, 24), scroll + i));
		snapRing = false;
		Graphics2D list = (Graphics2D) g.create();
		list.clipRect(0, top - 4, W, shown * 28 + 4);
		for (int i = 0; i < count; i++) {
			double y = top + (i - at) * 28;
			if (y < top - 28 || y > top + shown * 28) continue;
			Row row = rows.get(i);
			double up = lift(i), squash = pressed(i);
			// Buttons slide in one after another.
			double in = Anim.easeOut((now - viewAt - 0.05 - Math.max(0, i - scroll) * 0.04) / 0.3);
			double grow = 1.5 * up - 6 * squash;
			Graphics2D b = (Graphics2D) list.create();
			fade(b, in);
			b.translate(60 * (1 - in), y);
			b.setColor(blend(new Color(0x1C1C1E), Color.WHITE, Anim.clamp(up * 0.14 + squash * 0.25)));
			b.fill(new java.awt.geom.RoundRectangle2D.Double(10 - grow, -grow / 4, 160 + grow * 2, 24 + grow / 2, Ui.corner(14, 4), Ui.corner(14, 4)));
			// Coloured actions keep their colour as text, like Messages.
			b.setColor(row.color() == BLUE ? BLUE : row.color() == RED ? new Color(0xFF453A) : row.color() == GREEN ? new Color(0x30D158) : Color.WHITE);
			center(b, row.label(), 17);
			b.dispose();
		}
		list.dispose();
		g.setColor(Color.WHITE);
		if (app.equals("Google")) Web.paint(g);
	}

	private static void finish(Graphics2D g) {
		g.dispose();
		OUT.getRGB(0, 0, W * SHARP, H * SHARP, PIXELS, 0, W * SHARP);
		if (java.util.Arrays.equals(PIXELS, SENT)) return;
		var pixels = texture.getPixels();
		for (int i = 0; i < PIXELS.length; i++) {
			if (PIXELS[i] != SENT[i]) pixels.setPixel(i % (W * SHARP), i / (W * SHARP), PIXELS[i]);
		}
		System.arraycopy(PIXELS, 0, SENT, 0, PIXELS.length);
		texture.upload();
	}
}
