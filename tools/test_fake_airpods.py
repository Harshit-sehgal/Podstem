"""Exercise the simulator without an emulator. The Android parser reads the same fixture."""
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, Mock

from fake_airpods import FakeAirPods, MODELS

FIXTURE = Path(__file__).resolve().parents[1] / "android/core/src/test/resources/simulator-battery.hex"


class SimulatorTest(unittest.IsolatedAsyncioTestCase):
    async def test_case_ears_and_battery(self):
        for model in MODELS:
            with self.subTest(model=model):
                buds = FakeAirPods(model)
                buds.advertise = AsyncMock()
                buds.channel = Mock()
                self.assertEqual(buds.advert()[12], 8)
                await buds.command("lid open")
                self.assertEqual(buds.advert()[12], 0)
                await buds.command("ear in out")
                buds.channel.write.assert_called_with(bytes.fromhex("0400040006000001"))
                await buds.command("battery left 15 charging")
                buds.channel.write.assert_called_with(bytes.fromhex(FIXTURE.read_text()))
                await buds.command("ear case case")
                await buds.command("lid closed")
                self.assertEqual(buds.advert()[12], 8)
                self.assertEqual(buds.advert()[7:9], bytes(MODELS[model]))


if __name__ == "__main__":
    unittest.main()
