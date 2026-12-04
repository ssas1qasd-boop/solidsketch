---
name: guide-c4-c-the-ai-assistant-builds-it-from-the-pd
description: User guide, chapter 4 (from a drawing to a part), page 116: C · The AI assistant builds it from the PDF
version: 1
load: match
triggers: assistant, builds, pdf, hexnut
---

# C · The AI assistant builds it from the PDF
1 Open the chat: the three-dots menu > AI assistant (or the robot button).
2 Tap + > Files and pick Bolt_M12_drawing.pdf. The app reads each page as a picture and takes the printed
numbers as text (M12 × 1.75 × 80, b = 60, s = 19, k = 8, m = 7, Ø10.1, 1.5 × 45°, 30°).
3 Type: "Model the part in the attached drawing." and send.
4 One agent works. It writes three commands: hexBolt (the values from the drawing), hexNut at z = 40, and
a Subtract that keeps the bolt, so the nut gets its thread. Then it says what it made.
Chat: PDF + answer Front Side 3D
Which model ran here
These pictures are from the emulator (Android 15). It has no NPU, so the same Gemma 4 E2B model ran as
its CPU build on the test machine and the app talked to it. On the S25 Ultra the app uses the NPU build of
the same model inside the APK; that run is still to be checked on the phone.
CHAPTER 4 · EXAMPLE: THE M12 BOLT · PART C
The result, measured
Three runs in a row, each measured on the model
Hand-made model (bolt-m12.ss) AI run 1 AI run 2 AI run 3
Bodies 2 2 2 2
Bolt size 21.94 × 19 × 88 21.94 × 19 × 88 21.94 × 19 × 88 21.94 × 19 × 88
Bolt volume 10,789.5 mm³ 10,797.0 (+0.07 %) 10,797.0 10,797.0
Nut position z 40 to 47 z 40 to 47 z 40 to 47 z 40 to 47
Nut volume 1,464.6 mm³ 1,464.9 (+0.02 %) 1,464.9 1,464.9
Tim

Gemma's tool for this (docs/ai/TOOLS.md), one line:
{"tool":"hexNut","d":12,"pitch":1.75,"s":18,"m":10.8,"hole":10.1,"chamfer":30,"x":0,"y":0,"z":40}
