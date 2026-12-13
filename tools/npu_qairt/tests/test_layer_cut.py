"""layer_check.cut keeps the first nodes, exposes the tensors that cross the cut as typed outputs and filters the input list."""
import os, sys, tempfile, numpy as np, onnx
from onnx import helper as h, TensorProto as T
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")); import layer_check as lc
d = tempfile.mkdtemp(); W = onnx.numpy_helper.from_array(np.ones((4, 4), np.float32), "W")
nodes = [h.make_node("MatMul", ["x", "W"], ["a"], name="n0"), h.make_node("Relu", ["a"], ["b"], name="n1"),
         h.make_node("Add", ["b", "y"], ["c"], name="n2"), h.make_node("Relu", ["c"], ["z"], name="n3")]
g = h.make_graph(nodes, "g", [h.make_tensor_value_info("x", T.FLOAT, [1, 4]), h.make_tensor_value_info("y", T.FLOAT, [1, 4])],
                 [h.make_tensor_value_info("z", T.FLOAT, [1, 4])], [W])
m = h.make_model(g, opset_imports=[h.make_opsetid("", 17)]); m.ir_version = 10; onnx.save(m, d + "/m.onnx")
open(d + "/l.txt", "w").write("x:=/a/x.raw y:=/a/y.raw\n")
lc.cut(d + "/m.onnx", 0.5, d + "/c.onnx", d + "/l.txt", d + "/c.txt")
c = onnx.load(d + "/c.onnx"); onnx.checker.check_model(c)
assert [o.name for o in c.graph.output] == ["b"] and [i.name for i in c.graph.input] == ["x"]
assert open(d + "/c.txt").read().strip() == "x:=/a/x.raw"
print("test_layer_cut OK")
