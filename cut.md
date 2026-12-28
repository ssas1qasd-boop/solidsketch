Traceback (most recent call last):
  File "/home/runner/work/solidsketch/solidsketch/tools/clay/map_touch_cut.py", line 11, in <module>
    rec = {k: day(t) if k > 1 else t for k, t in rec.items()}; marks = [(day(t), m) for t, m in marks]; t0, end = marks[0][0], marks[-1][0]; assert marks[-1][1] == 'stop'; marks = marks[:-1]
                                                                                                                                                    ^^^^^^^^^^^^^^^^^^^^^^
AssertionError
PROBLEM: the cut failed
