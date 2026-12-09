#!/usr/bin/env python3
"""Exercise the patched local SOCKS5 authentication and TCP relay using loopback only."""
import socket
import subprocess
import sys
import time


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def recv_exact(sock, size):
    data = bytearray()
    while len(data) < size:
        chunk = sock.recv(size - len(data))
        if not chunk:
            raise AssertionError("unexpected SOCKS close")
        data.extend(chunk)
    return bytes(data)


def handshake(sock, password):
    for value in b"\x05\x01\x02":
        sock.sendall(bytes([value]))
        time.sleep(0.01)
    require(recv_exact(sock, 2) == b"\x05\x02", "SOCKS server did not require credentials")
    auth = b"\x01\x09panadonik" + bytes([len(password)]) + password
    for value in auth:
        sock.sendall(bytes([value]))
        time.sleep(0.002)
    return recv_exact(sock, 2)


def main(binary):
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]
    process = subprocess.Popen([binary, "--ip", "127.0.0.1", "--port", str(port),
                                "--no-udp", "--socks5-user", "panadonik",
                                "--socks5-pass", "correct-secret"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            if process.poll() is not None:
                raise AssertionError("ByeDPI exited during startup")
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=0.1):
                    break
            except OSError:
                time.sleep(0.05)
        else:
            raise AssertionError("ByeDPI did not listen")

        with socket.create_connection(("127.0.0.1", port), timeout=2) as client:
            client.sendall(b"\x05\x01\x00")
            require(recv_exact(client, 2) == b"\x05\xff", "unauthenticated SOCKS client was accepted")

        with socket.create_connection(("127.0.0.1", port), timeout=2) as client:
            require(handshake(client, b"wrong-secret") == b"\x01\x01", "wrong password was accepted")

        with socket.socket() as echo:
            echo.bind(("127.0.0.1", 0))
            echo.listen(1)
            target_port = echo.getsockname()[1]
            with socket.create_connection(("127.0.0.1", port), timeout=2) as client:
                require(handshake(client, b"correct-secret") == b"\x01\x00", "valid credentials were rejected")
                request = b"\x05\x01\x00\x01\x7f\x00\x00\x01" + target_port.to_bytes(2, "big")
                client.sendall(request)
                response = recv_exact(client, 10)
                require(response[:2] == b"\x05\x00", "SOCKS CONNECT failed")
                peer, _ = echo.accept()
                with peer:
                    client.sendall(b"route-check")
                    require(peer.recv(11) == b"route-check", "SOCKS tunnel did not relay bytes")
                    peer.sendall(b"route-check")
                require(recv_exact(client, 11) == b"route-check", "SOCKS tunnel did not return bytes")
        print("ByeDPI SOCKS5 auth, partial credentials, denial, and loopback TCP relay: PASS")
    finally:
        process.terminate()
        try:
            process.wait(timeout=2)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(timeout=2)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("usage: test-byedpi-auth.py PATH_TO_HOST_CIADPI")
    main(sys.argv[1])
