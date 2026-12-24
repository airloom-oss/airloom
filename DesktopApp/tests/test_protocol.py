import unittest
import struct

from airloom_desktop.protocol import (
    AirloomPacket,
    ChunkReassembler,
    PacketType,
    chunk_envelope,
    decode_adpcm,
    decode_frame,
    derive_session_key,
    encode_adpcm,
    encrypt_frame,
)


class PacketTests(unittest.TestCase):
    def test_packet_header_matches_airloom_core(self):
        packet = AirloomPacket(0x0102030405060708, 0xA1B2C3D4, 3, PacketType.VOICE, b"pcm")
        encoded = packet.encode()
        self.assertEqual(encoded[:14], bytes.fromhex("0102030405060708a1b2c3d40301"))
        self.assertEqual(AirloomPacket.decode(encoded), packet)

    def test_rejects_short_and_unknown_packets(self):
        with self.assertRaises(ValueError):
            AirloomPacket.decode(bytes(13))
        with self.assertRaises(ValueError):
            AirloomPacket.decode(bytes(13) + b"\xff")


class AudioCodecTests(unittest.TestCase):
    def test_adpcm_preserves_exact_sample_count(self):
        pcm = b"".join((i * 197 % 65536 - 32768).to_bytes(2, "little", signed=True) for i in range(160))
        encoded = encode_adpcm(pcm)
        self.assertEqual(len(encoded), 84)
        self.assertEqual(len(decode_adpcm(encoded)), len(pcm))
        self.assertEqual(decode_adpcm(encoded)[:2], pcm[:2])

    def test_adpcm_wire_bytes_match_android(self):
        pcm = struct.pack("<8h", 0, 1000, -1000, 32767, -32768, 12345, -23456, 1)
        self.assertEqual(encode_adpcm(pcm).hex(), "00008008f7f7f702")

    def test_odd_sample_counts_decode_without_padding(self):
        for sample_count in (1, 2, 159, 255):
            pcm = struct.pack(f"<{sample_count}h", *([1234] * sample_count))
            self.assertEqual(len(decode_adpcm(encode_adpcm(pcm))), len(pcm))

    def test_single_sample_and_raw_pcm(self):
        single = b"\x34\x12"
        self.assertEqual(decode_adpcm(encode_adpcm(single)), single)
        pcm = bytes(range(128)) * 2
        self.assertEqual(decode_adpcm(pcm), pcm)

    def test_rejects_non_pcm_and_oversized_frames(self):
        with self.assertRaises(ValueError):
            encode_adpcm(b"\x01")
        with self.assertRaises(ValueError):
            encode_adpcm(bytes(512))


class EncryptionAndChunkTests(unittest.TestCase):
    def test_key_derivation_and_authenticated_frame(self):
        key = derive_session_key(" y9qz3x ")
        self.assertEqual(
            key.hex(),
            "9581bab2ff6c80903019aef735bc0fcf0f3a734275f645ae32a67d94828ccb3e",
        )
        self.assertEqual(key, derive_session_key("Y9QZ3X"))
        envelope = encrypt_frame(1, b"packet data", key)
        frame_type, plaintext = decode_frame(envelope, key)
        self.assertEqual((frame_type, plaintext), (1, b"packet data"))

    def test_session_codes_are_six_ascii_alphanumerics(self):
        for invalid_code in ("short", "ÅBC123", "Y9-QZ3"):
            with self.assertRaises(ValueError):
                derive_session_key(invalid_code)

    def test_aes_gcm_wire_vector(self):
        key = derive_session_key("Y9QZ3X")
        sealed = bytes.fromhex(
            "01"
            "000102030405060708090a0b"
            "822bbf38a5e5b4d4b3f6491e624eefb035539c2cdf392076a249dcb42af2"
        )
        self.assertEqual(decode_frame(sealed, key), (1, b"airloom packet"))

    def test_reassembles_out_of_order_chunks(self):
        message = bytes(range(256)) * 2
        chunks = chunk_envelope(message, 40, message_id=0x1234)
        reassembler = ChunkReassembler()
        result = None
        for chunk in reversed(chunks):
            result = reassembler.accept("peer", chunk) or result
        self.assertEqual(result, message)


if __name__ == "__main__":
    unittest.main()
