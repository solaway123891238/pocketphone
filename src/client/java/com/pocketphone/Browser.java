package com.pocketphone;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import javax.imageio.ImageIO;
import org.lwjgl.glfw.GLFW;

// A real web page inside the phone, with no extra mod: the Edge or Chrome already on the computer
// runs unseen, sends pictures of the page here, and gets the clicks and typing back.
final class Browser {
	// Where the page sits on the phone's screen, and its size in web pixels.
	static final int X = 8, Y = 52, W = 164, H = 212, WIDE = 360, TALL = 465;
	static volatile String status = "";
	static volatile BufferedImage frame;
	private static Process process;
	private static volatile WebSocket socket;
	private static volatile String wanted;
	// Goes up on every start and close, so old threads know to quit.
	private static volatile int current;
	private static int message;
	private static CompletableFuture<?> sending = CompletableFuture.completedFuture(null);

	static {
		// The unseen browser must not outlive the game.
		Runtime.getRuntime().addShutdownHook(new Thread(Browser::close));
	}

	static boolean available() {
		return find() != null;
	}

	static synchronized void open(String url) {
		wanted = url;
		if (socket != null) {
			navigate(url);
			return;
		}
		if (process != null && process.isAlive()) return;
		Path browser = find();
		if (browser == null) {
			status = "Needs Edge or Chrome";
			return;
		}
		status = "Starting browser...";
		int mine = ++current;
		try {
			// Its own empty profile: your normal browser and its logins are not touched.
			Path profile = Skin.DIR.resolve("browser");
			Files.createDirectories(profile);
			Files.deleteIfExists(profile.resolve("DevToolsActivePort"));
			process = new ProcessBuilder(browser.toString(), "--headless=new", "--force-device-scale-factor=2", "--remote-debugging-port=0",
					"--user-data-dir=" + profile.toAbsolutePath(), "--no-first-run", "--no-default-browser-check",
					"--autoplay-policy=no-user-gesture-required", "--window-size=" + WIDE + "," + TALL, "about:blank")
					.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			Thread thread = new Thread(() -> connect(profile.resolve("DevToolsActivePort"), mine), "phone-browser");
			thread.setDaemon(true);
			thread.start();
		} catch (Exception e) {
			e.printStackTrace();
			status = "Browser would not start";
		}
	}

	private static void connect(Path portFile, int mine) {
		try {
			var http = HttpClient.newHttpClient();
			// The browser writes its port to this file once it is ready.
			for (int i = 0; i < 100 && mine == current; i++) {
				Thread.sleep(100);
				if (!Files.exists(portFile)) continue;
				var lines = Files.readAllLines(portFile);
				if (lines.isEmpty()) continue;
				var list = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + lines.get(0).trim() + "/json/list")).build(),
						HttpResponse.BodyHandlers.ofString());
				for (var item : JsonParser.parseString(list.body()).getAsJsonArray()) {
					var tab = item.getAsJsonObject();
					if (!tab.get("type").getAsString().equals("page")) continue;
					WebSocket made = http.newWebSocketBuilder().buildAsync(URI.create(tab.get("webSocketDebuggerUrl").getAsString()), listener(mine)).join();
					setUp(made, mine);
					return;
				}
			}
			if (mine == current) status = "Browser would not start";
		} catch (Exception e) {
			e.printStackTrace();
			if (mine == current) status = "Browser would not start";
		}
	}

	private static synchronized void setUp(WebSocket made, int mine) {
		if (mine != current) {
			made.abort();
			return;
		}
		socket = made;
		// Shaped like a phone, so sites show their phone layout.
		send("Emulation.setDeviceMetricsOverride", "width", WIDE, "height", TALL, "deviceScaleFactor", 2, "mobile", true);
		send("Network.setUserAgentOverride", "userAgent",
				"Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36");
		send("Page.enable");
		send("Page.startScreencast", "format", "jpeg", "quality", 90, "maxWidth", WIDE * 2, "maxHeight", TALL * 2);
		navigate(wanted);
	}

	private static WebSocket.Listener listener(int mine) {
		return new WebSocket.Listener() {
			private final StringBuilder text = new StringBuilder();

			@Override
			public CompletionStage<?> onText(WebSocket from, CharSequence part, boolean last) {
				text.append(part);
				if (last) {
					try {
						receive(text.toString(), mine);
					} catch (Exception e) {
						e.printStackTrace();
					}
					text.setLength(0);
				}
				from.request(1);
				return null;
			}
		};
	}

	private static void receive(String json, int mine) throws Exception {
		var got = JsonParser.parseString(json).getAsJsonObject();
		if (mine != current || !got.has("method") || !got.get("method").getAsString().equals("Page.screencastFrame")) return;
		var picture = got.getAsJsonObject("params");
		var image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(picture.get("data").getAsString())));
		if (image != null) {
			frame = image;
			status = "";
		}
		// Ask for the next one.
		send("Page.screencastFrameAck", "sessionId", picture.get("sessionId").getAsInt());
	}

	// Sends one command. Values are given as name, value, name, value.
	private static synchronized void send(String method, Object... values) {
		WebSocket to = socket;
		if (to == null) return;
		var params = new JsonObject();
		for (int i = 0; i < values.length; i += 2) {
			String name = (String) values[i];
			if (values[i + 1] instanceof Number n) params.addProperty(name, n);
			else if (values[i + 1] instanceof Boolean b) params.addProperty(name, b);
			else params.addProperty(name, String.valueOf(values[i + 1]));
		}
		var command = new JsonObject();
		command.addProperty("id", ++message);
		command.addProperty("method", method);
		command.add("params", params);
		String text = command.toString();
		// One at a time: a web socket cannot send two messages at once.
		sending = sending.handle((a, b) -> null).thenCompose(a -> to.sendText(text, true));
	}

	private static void navigate(String url) {
		status = "Loading...";
		send("Page.navigate", "url", url);
	}

	static void back() {
		send("Runtime.evaluate", "expression", "history.back()");
	}

	static void reload() {
		send("Page.reload");
	}

	// Positions are on the phone's screen. Type is mousePressed, mouseReleased or mouseMoved.
	static void mouse(String type, double x, double y) {
		boolean move = type.equals("mouseMoved");
		send("Input.dispatchMouseEvent", "type", type, "x", x(x), "y", y(y), "button", move ? "none" : "left", "clickCount", move ? 0 : 1);
	}

	static void wheel(double x, double y, double by) {
		send("Input.dispatchMouseEvent", "type", "mouseWheel", "x", x(x), "y", y(y), "deltaX", 0, "deltaY", -by * 100);
	}

	static void type(String text) {
		send("Input.insertText", "text", text);
	}

	// The keys that do something in a web page but type no letter.
	static void key(int key, boolean down) {
		String name = switch (key) {
			case GLFW.GLFW_KEY_ENTER -> "Enter";
			case GLFW.GLFW_KEY_BACKSPACE -> "Backspace";
			case GLFW.GLFW_KEY_LEFT -> "ArrowLeft";
			case GLFW.GLFW_KEY_UP -> "ArrowUp";
			case GLFW.GLFW_KEY_RIGHT -> "ArrowRight";
			case GLFW.GLFW_KEY_DOWN -> "ArrowDown";
			default -> null;
		};
		if (name == null) return;
		int code = switch (name) {
			case "Enter" -> 13;
			case "Backspace" -> 8;
			case "ArrowLeft" -> 37;
			case "ArrowUp" -> 38;
			case "ArrowRight" -> 39;
			default -> 40;
		};
		send("Input.dispatchKeyEvent", "type", down ? "keyDown" : "keyUp", "key", name, "code", name, "windowsVirtualKeyCode", code,
				"text", down && code == 13 ? "\r" : "");
	}

	static synchronized void close() {
		current++;
		if (socket != null) socket.abort();
		socket = null;
		if (process != null) {
			process.descendants().forEach(ProcessHandle::destroyForcibly);
			process.destroyForcibly();
		}
		process = null;
		frame = null;
		status = "";
		sending = CompletableFuture.completedFuture(null);
	}

	static boolean inside(double x, double y) {
		return x >= X && x < X + W && y >= Y && y < Y + H;
	}

	private static int x(double phone) {
		return (int) ((phone - X) * WIDE / W);
	}

	private static int y(double phone) {
		return (int) ((phone - Y) * TALL / H);
	}

	// Edge comes with Windows. Chrome, Brave and Chromium work too.
	private static Path find() {
		for (String root : new String[] {System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"), System.getenv("LOCALAPPDATA")}) {
			if (root == null) continue;
			for (String inside : new String[] {"Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe",
					"BraveSoftware/Brave-Browser/Application/brave.exe"}) {
				Path path = Path.of(root, inside.split("/"));
				if (Files.isRegularFile(path)) return path;
			}
		}
		for (String path : new String[] {"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
				"/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge", "/usr/bin/google-chrome", "/usr/bin/chromium",
				"/usr/bin/chromium-browser", "/usr/bin/microsoft-edge"}) {
			if (Files.isRegularFile(Path.of(path))) return Path.of(path);
		}
		return null;
	}
}
