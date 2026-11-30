"""scripts/sky_clips.py cuts each step out of the emulator recording by the recording's own start time.

Run: python3 -m unittest discover -s tests/tools
Case: emulator run 46460866066 (k6). Its screen recording started at 16:59:20.4 (logged by scripts/emulator_check.sh in
rec-start.txt), 11 s before the run.log "plan:" line; the old guess (plan - 3 s) cut the Revolve step 8 s too early, so
the clip showed the gesture half done (278 degrees) instead of the finished 360-degree ring.
"""
import os, sys, unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), '..', '..', 'scripts'))
import sky_clips  # noqa: E402

LOG = """[16:59:31] plan: k6
[16:59:33] step 1: Open crankshaft.ss (open crankshaft.ss)
[17:00:10]   -> ok in 12.0s
[17:01:49] step 20: 24 revolve: hold the axis, one circle (sky k6 revolve 10 1)
[17:01:55]   -> ok in 6.1s
[17:01:58] step 21:   N typed (a big body may lie under the writing corner) (sky key N)
[17:01:59]   -> ok in 1.1s
[17:02:20] step 22: 25 later (x)
[17:02:21]   -> ok in 1.0s""".splitlines()
REC = ["1 16:59:20.400", "2 17:02:11.100"]


class Window(unittest.TestCase):
    def test_revolve_is_cut_from_the_recording_start(self):
        piece, a, d = sky_clips.window(LOG, sky_clips.rec_starts(REC), '24 revolve')
        self.assertEqual(piece, 0)
        # step 20 starts 17:01:49 = 148.6 s after the recording start (+ about 0.5 s until screenrecord records)
        self.assertAlmostEqual(a, 148.6 - 0.5 - 1, delta=0.2)
        # the clip runs to 1 s before the next step (the result drawn, the screenshots taken; the next letter not yet)
        self.assertAlmostEqual(a + d, 17 * 3600 + 1 * 60 + 57 - (16 * 3600 + 59 * 60 + 20.4) - 0.5, delta=0.2)

    def test_a_step_in_the_second_piece(self):
        piece, a, _ = sky_clips.window(LOG, sky_clips.rec_starts(REC), '25 later')
        self.assertEqual(piece, 1)
        self.assertAlmostEqual(a, 17 * 3600 + 2 * 60 + 20 - (17 * 3600 + 2 * 60 + 11.1) - 0.5 - 1, delta=0.2)


if __name__ == '__main__':
    unittest.main()
