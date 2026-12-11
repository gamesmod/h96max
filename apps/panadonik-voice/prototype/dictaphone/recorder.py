#!/usr/bin/env python3
"""Dictaphone prototype state machine (issue #57): explicit start/stop, local save,
playback, and refusal paths. Reference for the future app: no hidden recording,
no network, no audio leaves the device; the mic button keeps its meaning.
"""
import os
import time


class RecorderError(Exception):
    pass


class Dictaphone:
    """States: idle -> recording -> idle. Saves WAV-like PCM into a local dir."""

    def __init__(self, out_dir, now=time.time):
        self.out_dir = out_dir
        self._now = now
        self.state = "idle"
        self.current = None
        self.recordings = []

    def _require(self, permission, has_mic):
        if not permission:
            raise RecorderError("permission_denied")
        if not has_mic:
            raise RecorderError("no_microphone")

    def start(self, permission=True, has_mic=True):
        """Begin a visible recording; raises RecorderError on refusal."""
        if self.state == "recording":
            raise RecorderError("already_recording")
        self._require(permission, has_mic)
        os.makedirs(self.out_dir, exist_ok=True)
        name = time.strftime("rec-%Y%m%d-%H%M%S", time.gmtime(self._now())) + ".pcm"
        self.current = {"name": name, "started": self._now()}
        self.state = "recording"
        return name

    def stop(self, save=True):
        """Stop and keep the file locally, or discard on cancel."""
        if self.state != "recording" or self.current is None:
            raise RecorderError("not_recording")
        name = self.current["name"]
        path = os.path.join(self.out_dir, name)
        if save:
            with open(path, "wb") as f:
                f.write(b"PCM16")  # placeholder payload in the prototype
            self.recordings.append(path)
        self.current = None
        self.state = "idle"
        return path if save else None

    def list_recordings(self):
        return list(self.recordings)

    def play(self, name):
        """Play a saved recording locally; only files we created are playable."""
        if self.state == "recording":
            raise RecorderError("busy_recording")
        path = os.path.join(self.out_dir, os.path.basename(name))
        if path not in self.recordings or not os.path.isfile(path):
            raise RecorderError("not_found")
        return path
