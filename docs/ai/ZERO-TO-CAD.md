# Zero-to-CAD conversion (owner 2026-12-04)

Source: huggingface 0x3/Zero-To-CAD-1m (Apache-2.0, `docs/LICENSES.md`). Never committed. Never in the APK.

## Steps
1. `bash scripts/fetch_zero2cad.sh`: a venv with CadQuery, then `tools/z2c/fetch_select.py`.
   - It reads only the code columns, about 2 MB per parquet file instead of about 110 MB of images.
   - The train split is read until every operation has its quota: revolve, loft, sweep, shell, fillet/chamfer, patterns and holes/threads, 700 each. The rest are plain extrudes. 15,000 in total.
   - 1,000 come from the test split as the exam. They are never trained on.
   - Output: `build/z2c/select.jsonl` and `select.md`.
2. Convert (next):
   - Each CadQuery program is run with the real kernel (CadQuery), with the Workplane operations traced.
   - Each traced operation becomes our map line with world numbers:
     - box / extrude / cut → createBlock or sketchExtrude (lines, arcs, circles on the workplane's plane);
     - hole → hole (or sketchExtrude subtract when it is not drilled from a + side);
     - polarArray holes → holeCircle;
     - revolve, loft, sweep, shell, mirror, patterns → the TOOLS.md tools;
     - fillet / chamfer → fillet / chamfer only when the chosen edges are the body's top / bottom / all edges.
   - A sample with an operation we cannot say exactly is dropped, and the reason is counted.
3. Build each converted sample with the app's own geometry. Compare it with CadQuery's solid: body count, box ± 0.05, volume ± 0.5 %.
4. Render the drawing PDF from the converted part, as the factory does.
5. Pass the data gate (100 %) and the check gate.
6. Then add the samples to the training mix. The exam samples are only for the final test.
