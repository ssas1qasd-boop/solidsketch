"""train.py's as_ids(): apply_chat_template(tokenize=True) gives a list, a list of lists, a dict / BatchEncoding with
input_ids, or a tokenizers.Encoding (Kaggle 2026-12-04: "Could not infer dtype of tokenizers.Encoding"). All -> list of int.
Run: python3 tools/train/tests/test_ids.py"""
import ast, os

src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
fn = next(n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "as_ids")
g = {}; exec(compile(ast.Module([fn], []), "train.py", "exec"), g); as_ids = g["as_ids"]


class Enc:   # tokenizers.Encoding
    def __init__(self, ids): self.ids = ids


class Batch(dict):   # transformers.BatchEncoding: a dict whose input_ids may hold Encodings or lists
    pass


for x in ([1, 2, 3], [[1, 2, 3]], {"input_ids": [1, 2, 3]}, {"input_ids": [[1, 2, 3]]}, Batch(input_ids=[1, 2, 3]),
          Enc([1, 2, 3]), [Enc([1, 2, 3])], Batch(input_ids=Enc([1, 2, 3]))):
    got = as_ids(x)
    assert got == [1, 2, 3] and all(type(i) is int for i in got), (x, got)
print("as_ids: 8/8")
