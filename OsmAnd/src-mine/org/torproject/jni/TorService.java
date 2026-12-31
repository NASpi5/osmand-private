package org.torproject.jni;

/**
 * What the app needs of Tor's library. That is built for a service of this very name (github.com/guardianproject/tor-android) and finds the functions and both fields by their names,
 * so none of them may be called anything else, and proguard-mine.pro keeps them. The service itself is not in the app: TorProcess runs Tor, in a process of its own.
 */
public final class TorService {

	/** Where the library keeps its configuration. It makes none where this is 0. */
	private long torConfiguration = -1;

	private int torControlFd = -1;

	public native boolean createTorConfiguration();

	/** [arguments]: as a shell would give them, the name of the program first. */
	public native boolean mainConfigurationSetCommandLine(String[] arguments);

	/** Runs Tor on this thread, until it has ended: 0 if all was well. Once in a process and no more. */
	public native int runMain();
}
