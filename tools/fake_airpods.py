#!/usr/bin/env python3
"""Fake AirPods Pro for the Android emulator, so the app can be tested without the real thing.

Needs `pip install "bumble[android]"` and an emulator started from the SDK (its netsimd carries the
virtual radio). It speaks only what the app reads and writes: classic pairing, an A2DP sink, the
accessory protocol on PSM 0x1001, and the BLE proximity advertisement. Replies are modelled on the
app's parsers, so this checks the app's behaviour and Android's Bluetooth stack, not Apple's firmware.

Drive it by sending lines to localhost:7777, for example  echo "ear in in" | nc -q1 localhost 7777
"""
import asyncio
import math
import os
import struct
import sys

from bumble import a2dp, avdtp, core, l2cap, sdp
from bumble.apps.speaker.speaker import Speaker
from bumble.device import AdvertisingParameters, Device, DeviceConfiguration
from bumble.hci import Address
from bumble.pairing import PairingConfig
from bumble.transport import open_transport
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

AACP_UUID = "74ec2172-0bad-4d01-8f77-997b2be0722a"
AACP_PSM = 0x1001
IRK = bytes(range(0x10, 0x20))
ENC_KEY = bytes(range(0x40, 0x50))
EAR = {"in": 0, "out": 1, "case": 2}
PRESS = {"single": 5, "double": 6, "triple": 7, "long": 8}
MOTION = 16
CASE, RIGHT, LEFT = 0x08, 0x02, 0x04
AUDIO_FILE = os.environ.get("AUDIO_FILE")  # gets the SBC frames the phone plays
FIRMWARE = os.environ.get("FIRMWARE", "8")  # major version; 9 asks for heart rate in another way
MIC_FILE = os.environ.get("MIC_FILE")
MODELS = {"A3048": (0x24, 0x20), "A2084": (0x0E, 0x20), "A3063": (0x27, 0x20)}


def aes(key, block):
    enc = Cipher(algorithms.AES(key), modes.ECB()).encryptor()
    return enc.update(block) + enc.finalize()


class FakeAirPods:
    def __init__(self, model):
        self.model = model
        self.microphone = None
        self.name = "Test AirPods Pro"
        self.channel = None
        self.connection = None
        self.battery = {LEFT: (84, 2), RIGHT: (81, 2), CASE: (57, 2)}  # level, 1 charging / 2 not / 4 absent
        self.ear = ["out", "out"]
        self.lid_open = False
        # listening mode NC, cycle set NC+transparency+adaptive, off not allowed, conversation awareness off
        self.controls = {0x0D: b"\x02", 0x1A: b"\x0e", 0x34: b"\x02", 0x28: b"\x02", 0x2E: b"\x32", 0x1B: b"\x02", 0x31: b"\x01"}
        self.sensors = {}
        self.bpm = 72
        self.pitch = 0.0
        self.gesture, self.gesture_until = "nod", 0.0

    def send(self, opcode, payload):
        if self.channel:
            self.channel.write(bytes([4, 0, 4, 0, opcode, 0]) + payload)

    def send_battery(self):
        body = b"".join(bytes([c, 1, level, status, 1]) for c, (level, status) in self.battery.items())
        self.send(0x04, bytes([len(self.battery)]) + body)

    def send_ear(self):
        self.send(0x06, bytes(EAR[e] for e in self.ear))

    def send_control(self, identifier):
        self.send(0x09, bytes([identifier]) + self.controls[identifier].ljust(4, b"\0"))

    def send_information(self):
        fields = ["\x05", self.name, self.model, "Apple Inc.", "TESTSERIAL", FIRMWARE + "1.2675000075000000.7432", FIRMWARE + "1.2675000075000000.7432",
                  "1.0.0", "com.apple.accessory.updater.app.71", "TESTLEFT", "TESTRIGHT", FIRMWARE + "454480"]
        self.send(0x1D, b"\x02\x00" + b"\0".join(f.encode() for f in fields) + b"\0")

    def on_packet(self, data):
        print("<-", data.hex(" "), flush=True)
        if len(data) < 6:
            return
        opcode, payload = data[4], data[6:]
        if data[0] == 0x00:  # connect
            self.channel.write(bytes([1, 0, 4, 0, 0, 0]) + bytes(10))
        elif opcode == 0x0F:  # notification request: everything is told at once
            self.send(0x08, b"\x01\x00\x02")
            self.send_information()
            self.send_battery()
            self.send_ear()
            for identifier in self.controls:
                self.send_control(identifier)
        elif opcode == 0x09:
            self.controls[payload[0]] = payload[1:]
            self.send_control(payload[0])
        elif opcode == 0x30:
            self.send(0x31, b"\x02" + bytes([1, 0, 16, 0]) + IRK + bytes([4, 0, 16, 0]) + ENC_KEY)
        elif opcode == 0x17:
            self.on_sensor_request(payload[6:])
        elif opcode == 0x58 and MIC_FILE:
            if self.microphone:
                self.microphone.cancel()
            self.microphone = asyncio.ensure_future(self.stream_microphone()) if payload[4] == 0 else None
        elif opcode == 0x1A:
            self.name = payload[3 : 3 + payload[1] + (payload[2] << 8)].decode(errors="replace")

    async def stream_microphone(self):
        """Four 7.5 ms AAC-ELD access units in each packet. MIC_FILE holds them as u16 length + bytes."""
        data, offset, timestamp = open(MIC_FILE, "rb").read(), 0, 0
        due = asyncio.get_running_loop().time()
        while self.channel and offset < len(data):
            packet = bytes([4, 0, 4, 0, 0x58, 0, 1, 0]) + bytes(14)
            for _ in range(4):
                length = int.from_bytes(data[offset : offset + 2], "little")
                packet += struct.pack("<IB", timestamp, length) + data[offset + 2 : offset + 2 + length]
                offset += 2 + length
                timestamp += 480
            self.channel.write(packet)
            due += 0.03
            await asyncio.sleep(max(0, due - asyncio.get_running_loop().time()))

    def on_aacp(self, channel):
        print("AACP open", flush=True)
        self.channel = channel
        channel.sink = self.on_packet
        channel.on("close", self.on_aacp_close)

    def on_aacp_close(self):
        print("AACP closed", flush=True)
        self.channel = None

    def advert(self):
        left, right, case = (self.battery[c] for c in (LEFT, RIGHT, CASE))
        coarse = lambda b: 15 if b[1] == 4 else b[0] // 10
        in_case = [e == "case" for e in self.ear]
        status = 0x01 | 0x20  # the left one is primary and is the one sending
        if all(in_case):
            status |= 0x04 | 0x40
        elif any(in_case):
            status |= 0x10
        # which bit is which ear depends on whether the sender is in the case
        first, second = self.ear if not status & 0x40 else self.ear[::-1]
        status |= 0x02 * (first == "in") | 0x08 * (second == "in")
        charging = (left[1] == 1) | (right[1] == 1) << 1 | (case[1] == 1) << 2
        exact = lambda b: 0xFF if b[1] == 4 else b[0] | 0x80 * (b[1] == 1)
        block = aes(ENC_KEY, bytes([0, exact(left), exact(right), exact(case)]) + bytes(12))
        body = bytes([0x07, 25, 0x01, *MODELS[self.model], status, coarse(right) << 4 | coarse(left),
                      charging << 4 | coarse(case), 0 if self.lid_open else 0x08, 0, 4]) + block
        return bytes([len(body) + 3, 0xFF, 0x4C, 0x00]) + body

    def address(self):  # resolvable with IRK, as the real ones are
        prand = bytes([0x11, 0x22, 0x43])  # little endian, top bits 01
        hashed = aes(IRK[::-1], bytes(13) + prand[::-1])[13:]
        return Address((hashed[::-1] + prand), Address.RANDOM_DEVICE_ADDRESS)

    async def advertise(self):
        if self.device.is_advertising:
            await self.device.stop_advertising()
        self.device.random_address = self.address()
        await self.device.start_advertising(advertising_data=self.advert(), scan_response_data=b"", auto_restart=True)

    def on_sensor_request(self, message):
        # SensorDataWX.service_settings { service, setting = 2, configuration = 01 + interval in us }
        start = message.index(0x42) + 2
        settings = message[start:]
        service, interval = settings[1], int.from_bytes(settings[7:11], "little") / 1e6
        if task := self.sensors.pop(service, None):
            task.cancel()
        print(f"sensor {service} every {interval} s", flush=True)
        if service == (19 if FIRMWARE == "9" else 84):
            return  # not how this firmware does it, so nothing comes back
        if interval:
            self.sensors[service] = asyncio.ensure_future(self.report(20 if service == 84 else service, interval))

    async def report(self, service, interval):
        sequence = 0
        while self.channel:
            payload = self.motion() if service == MOTION else bytes([0, self.bpm]) + bytes(16)
            command = bytes([0x08, service, 0x1A, len(payload)]) + payload
            message = bytes([0x08, sequence & 0x7F, 0x3A, len(command)]) + command
            self.send(0x17, struct.pack("<IH", 0x00100000, len(message)) + message)
            sequence += 1
            await asyncio.sleep(max(interval, 0.02))

    def motion(self):
        now = asyncio.get_running_loop().time()
        swing = 3 * math.sin(2 * math.pi * 1.5 * now) if now < self.gesture_until else 0.0
        rate = (0, 0, swing) if self.gesture == "nod" else (swing, swing, 0)
        pitch = math.radians(self.pitch)
        gravity = (math.cos(pitch) / 1.41, math.cos(pitch) / 1.41, math.sin(pitch))
        report = struct.pack("<BHQ", 5, 0, int(now * 1e6)) + struct.pack("<3h", 100, 200, 300)
        report += struct.pack("<3h", *(int(v * 512) for v in rate)) + struct.pack("<HBbbb", 0, 0, 0, 0, 0)
        report += struct.pack("<3h", 0, 0, 0) + struct.pack("<3h", *(int(v * 1024) for v in gravity)) + struct.pack("<fH", 0, 0)
        return bytes(9) + report

    async def command(self, line):
        verb, *args = line.split()
        if verb == "ear":
            self.ear = args
            self.send_ear()
        elif verb == "battery":  # battery left 15 [charging|absent]
            component = {"left": LEFT, "right": RIGHT, "case": CASE}[args[0]]
            self.battery[component] = (int(args[1]), {"charging": 1, "absent": 4}.get(args[2] if len(args) > 2 else "", 2))
            self.send_battery()
        elif verb == "press":  # press left double
            self.send(0x19, bytes([PRESS[args[1]], {"left": 1, "right": 2}[args[0]]]))
        elif verb == "speak":  # speak 1..9, as sent while the wearer talks
            self.send(0x4B, bytes([2, 0, 1, int(args[0])]))
        elif verb in ("nod", "shake"):
            self.gesture, self.gesture_until = verb, asyncio.get_running_loop().time() + 2.5
            return verb
        elif verb == "pitch":  # degrees forward
            self.pitch = float(args[0])
            return verb
        elif verb == "bpm":
            self.bpm = int(args[0])
            return verb
        elif verb == "control":
            self.controls[int(args[0], 16)] = bytes.fromhex(args[1])
            self.send_control(int(args[0], 16))
        elif verb == "raw":
            self.channel.write(bytes.fromhex("".join(args)))
        elif verb == "lid":
            self.lid_open = args[0] == "open"
        elif verb == "drop":
            if self.connection:
                await self.connection.disconnect()
        elif verb == "silent":
            await self.device.stop_advertising()
            return "silent"
        elif verb == "state":
            pass
        else:
            return "unknown command"
        await self.advertise()
        return f"linked={self.connection is not None} aacp={self.channel is not None} ear={self.ear} battery={self.battery} controls=" + str(
            {f"{k:02x}": v.hex() for k, v in self.controls.items()})

    async def serve(self, reader, writer):
        while line := (await reader.readline()).decode().strip():
            try:
                reply = await self.command(line)
            except Exception as e:  # a typo must not end the session
                reply = repr(e)
            writer.write(f"{reply}\n".encode())
            await writer.drain()
        writer.close()

    def on_connection(self, connection):
        if connection.transport != core.PhysicalTransport.BR_EDR:
            return
        print("linked", connection.peer_address, flush=True)
        self.connection = connection
        connection.on("disconnection", self.on_disconnection)

    def on_disconnection(self, reason):
        print("unlinked", reason, flush=True)
        self.connection = self.channel = None

    def on_avdtp(self, protocol):
        speaker = Speaker.__new__(Speaker)
        speaker.sampling_frequencies = None
        sink = protocol.add_sink(speaker.sbc_codec_capabilities())
        self.rtp = 0
        sink.on("start", lambda: print("audio started", flush=True))
        if AUDIO_FILE:
            sink.on("rtp_packet", self.save_audio)
        sink.on("suspend", lambda: print("audio suspended", flush=True))

    @staticmethod
    def save_audio(packet):
        with open(AUDIO_FILE, "ab") as f:
            f.write(packet.payload[1:])

    async def run(self, transport):
        if transport.startswith("android-netsim"):  # a fixed address, so the pairing survives a restart
            from bumble.transport import android_netsim
            chip = android_netsim.Chip
            android_netsim.Chip = lambda **kwargs: chip(address="F0:F1:F2:F3:F4:F5", **kwargs)
        async with await open_transport(transport) as (source, sink):
            config = DeviceConfiguration(name=self.name, address=Address("F0:F1:F2:F3:F4:F5"), class_of_device=0x240418)
            config.classic_enabled = True
            config.le_enabled = True
            config.keystore = "JsonKeyStore:/tmp/fake_airpods_keys.json"
            self.device = Device.from_config_with_hci(config, source, sink)
            aacp = [
                sdp.ServiceAttribute(sdp.SDP_SERVICE_RECORD_HANDLE_ATTRIBUTE_ID, sdp.DataElement.unsigned_integer_32(0x10002)),
                sdp.ServiceAttribute(sdp.SDP_BROWSE_GROUP_LIST_ATTRIBUTE_ID, sdp.DataElement.sequence([sdp.DataElement.uuid(sdp.SDP_PUBLIC_BROWSE_ROOT)])),
                sdp.ServiceAttribute(sdp.SDP_SERVICE_CLASS_ID_LIST_ATTRIBUTE_ID, sdp.DataElement.sequence([sdp.DataElement.uuid(core.UUID(AACP_UUID))])),
                sdp.ServiceAttribute(sdp.SDP_PROTOCOL_DESCRIPTOR_LIST_ATTRIBUTE_ID, sdp.DataElement.sequence([sdp.DataElement.sequence(
                    [sdp.DataElement.uuid(core.BT_L2CAP_PROTOCOL_ID), sdp.DataElement.unsigned_integer_16(AACP_PSM)])])),
            ]
            self.device.sdp_service_records = {0x10001: a2dp.make_audio_sink_service_sdp_records(0x10001), 0x10002: aacp}
            self.device.pairing_config_factory = lambda connection: PairingConfig(mitm=False)
            self.device.on("connection", self.on_connection)
            # Android uses a frame check sequence in ERTM. Otherwise the control channel drops replies.
            self.device.create_l2cap_server(l2cap.ClassicChannelSpec(psm=AACP_PSM, mtu=1024, fcs_enabled=True, mode=l2cap.TransmissionMode.ENHANCED_RETRANSMISSION), self.on_aacp)
            await self.device.power_on()
            self.listener = avdtp.Listener.for_device(self.device)
            self.listener.on("connection", self.on_avdtp)
            await self.device.set_discoverable(True)
            await self.device.set_connectable(True)
            await self.advertise()
            server = await asyncio.start_server(self.serve, "127.0.0.1", 7777)
            print("ready", self.device.public_address, flush=True)
            async with server:
                await source.wait_for_termination()


if __name__ == "__main__":
    asyncio.run(FakeAirPods(sys.argv[2] if len(sys.argv) > 2 else "A3048").run(sys.argv[1] if len(sys.argv) > 1 else "android-netsim"))
