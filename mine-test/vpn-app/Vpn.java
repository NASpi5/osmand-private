package mapsand.test.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A VPN for the checks. It takes the packets of one app, goes to each server for it by connections of its own, and says in the log whom it was asked for. With a real one a server
 * somewhere else would do that. Nothing gets lost between the phone and this app, so its half of TCP sends nothing twice. Of UDP it knows the look-up of names alone.
 *
 * Extras of the intent: "app", the package whose packets it takes; "routes", which addresses, as "0.0.0.0/0"; "names", whether it looks up names as well; "end" ends it.
 */
public class Vpn extends VpnService {

	private static final String TAG = "TestVpn";
	private static final String OWN = "10.9.0.2";
	private static final String NAMES = "10.9.0.1";
	/** Where the emulator itself looks names up. */
	private static final String NAMES_BEHIND = "10.0.2.3";

	private static final int FIN = 1, SYN = 2, RST = 4, PSH = 8, ACK = 16;
	private static final int TCP = 6, UDP = 17;

	private final ExecutorService threads = Executors.newCachedThreadPool();
	private Tunnel tunnel;

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		NotificationManager manager = getSystemService(NotificationManager.class);
		manager.createNotificationChannel(new NotificationChannel(TAG, TAG, NotificationManager.IMPORTANCE_LOW));
		startForeground(1, new Notification.Builder(this, TAG).setSmallIcon(android.R.drawable.ic_lock_lock).build());
		if (tunnel != null) {
			tunnel.end();
			tunnel = null;
		}
		if (intent.getBooleanExtra("end", false)) {
			Log.i(TAG, "ended");
			stopForeground(true);
			stopSelf();
			return START_NOT_STICKY;
		}
		try {
			if (prepare(this) != null) {
				throw new IOException("the phone has not been told to allow it");
			}
			String[] routes = intent.getStringExtra("routes").split(",");
			Builder builder = new Builder().setSession(TAG).setMtu(1500).addAddress(OWN, 32).addAllowedApplication(intent.getStringExtra("app"));
			for (String route : routes) {
				builder.addRoute(route.split("/")[0], Integer.parseInt(route.split("/")[1]));
			}
			if (intent.getBooleanExtra("names", true)) {
				builder.addDnsServer(NAMES);
			}
			ParcelFileDescriptor file = builder.establish();
			if (file == null) {
				throw new IOException("the phone does not allow it");
			}
			tunnel = new Tunnel(file);
			threads.execute(tunnel);
			Log.i(TAG, "begun for " + String.join(",", routes));
		} catch (Exception e) {
			Log.e(TAG, "not begun", e);
			stopSelf();
		}
		return START_NOT_STICKY;
	}

	/** What the phone sends into the VPN, and what comes back. */
	private class Tunnel implements Runnable {

		private final ParcelFileDescriptor file;
		private final FileOutputStream out;
		private final Map<String, Talk> talks = new ConcurrentHashMap<>();
		private volatile boolean isOn = true;

		Tunnel(ParcelFileDescriptor file) {
			this.file = file;
			out = new FileOutputStream(file.getFileDescriptor());
		}

		void end() {
			isOn = false;
		}

		@Override
		public void run() {
			FileDescriptor descriptor = file.getFileDescriptor();
			FileInputStream in = new FileInputStream(descriptor);
			byte[] packet = new byte[32767];
			StructPollfd wait = new StructPollfd();
			wait.fd = descriptor;
			wait.events = (short) OsConstants.POLLIN;
			try {
				while (isOn) {
					// A thread that waits in read() would keep the VPN up after its end
					if (!isThere(wait)) {
						continue;
					}
					int length = in.read(packet);
					if (length > 20 && packet[0] >> 4 == 4) {
						int head = (packet[0] & 15) * 4;
						if (packet[9] == TCP) {
							tcp(packet, head, length);
						} else if (packet[9] == UDP) {
							udp(packet, head, length);
						}
					}
				}
			} catch (Exception e) {
				Log.w(TAG, "the tunnel broke", e);
			}
			for (Talk talk : talks.values()) {
				talk.end();
			}
			try {
				file.close();
			} catch (IOException e) {
				Log.w(TAG, "the tunnel does not close", e);
			}
			Log.i(TAG, "gone");
		}

		private boolean isThere(StructPollfd packet) throws ErrnoException {
			try {
				return Os.poll(new StructPollfd[] {packet}, 200) > 0;
			} catch (ErrnoException e) {
				if (e.errno == OsConstants.EINTR) {
					return false;
				}
				throw e;
			}
		}

		private void tcp(byte[] p, int head, int length) throws IOException {
			byte[] goal = Arrays.copyOfRange(p, 16, 20);
			int port = shortAt(p, head), goalPort = shortAt(p, head + 2);
			int number = intAt(p, head + 4), heard = intAt(p, head + 8);
			int from = head + (p[head + 12] >> 4 & 15) * 4, flags = p[head + 13];
			String name = port + ">" + InetAddress.getByAddress(goal).getHostAddress() + ":" + goalPort;
			Talk talk = talks.get(name);
			if ((flags & SYN) != 0) {
				if (talk == null) {
					talk = new Talk(this, name, port, goal, goalPort, number + 1);
					talks.put(name, talk);
					Log.i(TAG, "to " + name.split(">")[1]);
					threads.execute(talk);
				}
			} else if (talk != null) {
				talk.hear(flags, number, heard, shortAt(p, head + 14), p, from, length - from);
			} else if ((flags & RST) == 0) {
				send(goal, goalPort, port, heard, number, RST, new byte[0], 0);
			}
		}

		private void udp(byte[] p, int head, int length) {
			int port = shortAt(p, head);
			byte[] goal = Arrays.copyOfRange(p, 16, 20);
			if (shortAt(p, head + 2) != 53) {
				return;
			}
			byte[] question = Arrays.copyOfRange(p, head + 8, length);
			threads.execute(() -> {
				try (DatagramSocket socket = new DatagramSocket()) {
					Log.i(TAG, "looks up " + nameIn(question));
					socket.setSoTimeout(8000);
					socket.send(new DatagramPacket(question, question.length, InetAddress.getByName(NAMES_BEHIND), 53));
					DatagramPacket answer = new DatagramPacket(new byte[4096], 4096);
					socket.receive(answer);
					int size = Math.min(answer.getLength(), 1400);
					byte[] packet = packet(goal, UDP, 8 + size);
					put(packet, 20, 53, 2);
					put(packet, 22, port, 2);
					put(packet, 24, 8 + size, 2);
					System.arraycopy(answer.getData(), 0, packet, 28, size);
					close(packet, 26);
				} catch (IOException e) {
					Log.w(TAG, "no answer to a name: " + e);
				}
			});
		}

		/** One packet of TCP to the app. */
		void send(byte[] goal, int goalPort, int port, int number, int heard, int flags, byte[] body, int length) throws IOException {
			boolean isFirst = (flags & SYN) != 0;
			int head = isFirst ? 24 : 20;
			byte[] packet = packet(goal, TCP, head + length);
			put(packet, 20, goalPort, 2);
			put(packet, 22, port, 2);
			put(packet, 24, number, 4);
			put(packet, 28, heard, 4);
			packet[32] = (byte) (head / 4 << 4);
			packet[33] = (byte) flags;
			put(packet, 34, 65535, 2);
			if (isFirst) {
				// Packets of this size at most
				put(packet, 40, 0x020405B4, 4);
			}
			System.arraycopy(body, 0, packet, 20 + head, length);
			close(packet, 36);
		}

		private byte[] packet(byte[] goal, int kind, int length) throws IOException {
			byte[] packet = new byte[20 + length];
			packet[0] = 0x45;
			put(packet, 2, packet.length, 2);
			packet[8] = 64;
			packet[9] = (byte) kind;
			System.arraycopy(goal, 0, packet, 12, 4);
			System.arraycopy(InetAddress.getByName(OWN).getAddress(), 0, packet, 16, 4);
			put(packet, 10, ~sum(packet, 0, 20, 0), 2);
			return packet;
		}

		/** Writes its sum to [at], and sends it. */
		private void close(byte[] packet, int at) throws IOException {
			int length = packet.length - 20;
			put(packet, at, ~sum(packet, 12, packet.length, packet[9] + length), 2);
			synchronized (out) {
				out.write(packet);
			}
		}
	}

	/** One connection of the app, and the one to the server that stands for it. */
	private class Talk implements Runnable {

		private final Tunnel tunnel;
		private final String name;
		private final int port, goalPort;
		private final byte[] goal;
		private final Socket socket = new Socket();
		/** The number of the next byte to the app, of the next from it, and up to where it has got everything. */
		private int mine = 1000, theirs, got = 1000;
		private int room = 65535;
		/** The server has said all it has to say, and the app. */
		private boolean isSaid, isHeard, isOver;

		Talk(Tunnel tunnel, String name, int port, byte[] goal, int goalPort, int theirs) {
			this.tunnel = tunnel;
			this.name = name;
			this.port = port;
			this.goal = goal;
			this.goalPort = goalPort;
			this.theirs = theirs;
		}

		@Override
		public void run() {
			try {
				socket.connect(new InetSocketAddress(InetAddress.getByAddress(goal), goalPort), 15000);
				say(SYN | ACK, new byte[0], 0);
				byte[] body = new byte[1400];
				for (int length; (length = socket.getInputStream().read(body)) > 0; ) {
					synchronized (this) {
						while (!isOver && mine - got + length > room) {
							wait(1000);
						}
						if (isOver) {
							return;
						}
						say(PSH | ACK, body, length);
					}
				}
				synchronized (this) {
					say(FIN | ACK, new byte[0], 0);
					isSaid = true;
					if (isHeard) {
						end();
					}
				}
			} catch (IOException | InterruptedException e) {
				try {
					say(RST | ACK, new byte[0], 0);
				} catch (IOException gone) {
					Log.w(TAG, "the tunnel takes nothing any more: " + gone);
				}
				end();
			}
		}

		private synchronized void say(int flags, byte[] body, int length) throws IOException {
			if (!isOver) {
				tunnel.send(goal, goalPort, port, mine, theirs, flags, body, length);
				mine += length + ((flags & (SYN | FIN)) != 0 ? 1 : 0);
			}
		}

		synchronized void hear(int flags, int number, int heard, int room, byte[] p, int from, int length) {
			if ((flags & RST) != 0) {
				end();
				return;
			}
			if (heard - got > 0) {
				got = heard;
			}
			this.room = room;
			notifyAll();
			try {
				boolean isNext = number == theirs;
				if (isNext && length > 0) {
					socket.getOutputStream().write(p, from, length);
					theirs += length;
				}
				if (isNext && (flags & FIN) != 0) {
					theirs++;
					isHeard = true;
					socket.shutdownOutput();
				}
				if (length > 0 || (flags & FIN) != 0) {
					say(ACK, new byte[0], 0);
				}
				if (isSaid && isHeard) {
					end();
				}
			} catch (IOException e) {
				end();
			}
		}

		synchronized void end() {
			isOver = true;
			notifyAll();
			tunnel.talks.remove(name, this);
			try {
				socket.close();
			} catch (IOException e) {
				Log.w(TAG, "a connection does not close: " + e);
			}
		}
	}

	private static String nameIn(byte[] question) {
		StringBuilder name = new StringBuilder();
		for (int at = 12; at < question.length && question[at] > 0; at += question[at] + 1) {
			name.append(name.length() > 0 ? "." : "").append(new String(question, at + 1, question[at]));
		}
		return name.toString();
	}

	private static int shortAt(byte[] p, int at) {
		return (p[at] & 255) << 8 | p[at + 1] & 255;
	}

	private static int intAt(byte[] p, int at) {
		return shortAt(p, at) << 16 | shortAt(p, at + 2);
	}

	private static void put(byte[] p, int at, int value, int bytes) {
		for (int i = 0; i < bytes; i++) {
			p[at + i] = (byte) (value >> 8 * (bytes - 1 - i));
		}
	}

	/** The sum that IP, TCP and UDP check a packet by. */
	private static int sum(byte[] p, int from, int to, int start) {
		long sum = start;
		for (int at = from; at < to; at += 2) {
			sum += (p[at] & 255) << 8 | (at + 1 < to ? p[at + 1] & 255 : 0);
		}
		while (sum >> 16 != 0) {
			sum = (sum & 0xffff) + (sum >> 16);
		}
		return (int) sum & 0xffff;
	}
}
