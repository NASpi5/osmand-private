"""Tor as the app meets it, on this machine: a SOCKS proxy that goes to each server for the app, and writes down which it was asked for. A server that comes by its name was not looked up by the phone
itself, which would have told somebody else of it."""
import socket
import struct
import threading
import time

HERE = "10.0.2.2"

def take(sock, count):
    got = b""
    while len(got) < count:
        part = sock.recv(count - len(got))
        if not part:
            raise ConnectionError("gone")
        got += part
    return got

def pass_on(source, goal):
    try:
        while part := source.recv(65536):
            goal.sendall(part)
    except OSError:
        pass
    for end in (source, goal):
        try:
            end.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass

class SocksServer:
    """The emulator knows this machine as 10.0.2.2."""

    def __init__(self):
        # When a server was asked for, whether by its name, and which with which port
        self.asked = []
        self.port = 0
        self.listener = None
        self.open()

    def open(self):
        """At the same port as before, if it was there before."""
        listener = socket.socket()
        listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        listener.bind(("127.0.0.1", self.port))
        listener.listen(64)
        self.port, self.listener = listener.getsockname()[1], listener
        threading.Thread(target=self.wait, args=(listener,), daemon=True).start()

    def close(self):
        """From here on nobody answers at that port."""
        listener, self.listener = self.listener, None
        if listener is None:
            return
        # A thread that waits in accept() keeps the port open until something comes
        try:
            listener.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        listener.close()

    def wait(self, listener):
        while self.listener is listener:
            try:
                caller, _ = listener.accept()
            except OSError:
                return
            threading.Thread(target=self.serve, args=(caller,), daemon=True).start()

    def serve(self, caller):
        with caller:
            try:
                caller.settimeout(120)
                # Who only looks whether somebody is there says nothing
                _, count = take(caller, 2)
                take(caller, count)
                caller.sendall(b"\x05\x00")
                _, _, _, kind = take(caller, 4)
                if kind == 3:
                    host = take(caller, take(caller, 1)[0]).decode()
                elif kind == 1:
                    host = socket.inet_ntoa(take(caller, 4))
                else:
                    host = socket.inet_ntop(socket.AF_INET6, take(caller, 16))
                port, = struct.unpack(">H", take(caller, 2))
                self.asked.append((time.time(), kind == 3, host, port))
                try:
                    server = socket.create_connection(("127.0.0.1" if host == HERE else host, port), 15)
                except OSError:
                    caller.sendall(b"\x05\x04\x00\x01" + bytes(6))
                    return
                with server:
                    server.settimeout(120)
                    caller.sendall(b"\x05\x00\x00\x01" + bytes(6))
                    back = threading.Thread(target=pass_on, args=(server, caller), daemon=True)
                    back.start()
                    pass_on(caller, server)
                    back.join()
            except OSError:
                pass

    @property
    def spot(self):
        return f"{HERE}:{self.port}"

    def servers(self, since=0.0):
        """Those asked for since then, with whether each came by its name."""
        return sorted({(host, named) for at, named, host, _ in self.asked if at >= since})
