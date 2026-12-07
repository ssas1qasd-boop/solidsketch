"""Stage 5 worker (Gemma 3 1B): rows converted to Gemma 3's chat (no system role: the system goes into the first user
turn), weights kept aligned, worker sources only, and the multi-turn spans on a Gemma-3-like template; the kernel's
copy of the multiturn block is identical."""
import json, os, sys, unittest
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "stage5"))
import gemma3_format as g3
from multiturn import encode


class Gemma3Tok:
    """Gemma 3's template shape: <start_of_turn>user|model ... <end_of_turn>; a system message is an error."""
    def apply_chat_template(self, msgs, add_generation_prompt=False, tokenize=True):
        t = "<bos>"
        for m in msgs:
            if m["role"] == "system": raise ValueError("no system role")
            t += "<start_of_turn>" + ("model" if m["role"] == "assistant" else "user") + "\n" + m["content"] + "<end_of_turn>\n"
        if add_generation_prompt: t += "<start_of_turn>model\n"
        return [ord(c) for c in t]


ROW = {"messages": [{"role": "system", "content": "SYS"}, {"role": "user", "content": "Bodies: none\nTask: disc"},
                    {"role": "assistant", "content": "CLAIM"}, {"role": "user", "content": "Tool error"},
                    {"role": "assistant", "content": "CALL"}, {"role": "user", "content": "Result"}, {"role": "assistant", "content": "DONE"}],
       "weights": [0, 0, 0, 0, 1, 0, 1], "source": "team_nudge", "lang": "en", "sample": "s"}


class Gemma3(unittest.TestCase):
    def test_system_folded_into_the_first_user_turn(self):
        r = g3.to_gemma3(ROW)
        self.assertEqual(["user", "assistant", "user", "assistant", "user", "assistant"], [m["role"] for m in r["messages"]])
        self.assertEqual("SYS\n\nBodies: none\nTask: disc", r["messages"][0]["content"])
        self.assertEqual([0, 0, 0, 1, 0, 1], r["weights"])

    def test_rows_without_system_or_weights(self):
        r = g3.to_gemma3({"messages": [{"role": "user", "content": "q"}, {"role": "assistant", "content": "a"}]})
        self.assertEqual("q", r["messages"][0]["content"]); self.assertNotIn("weights", r)

    def test_old_one_message_rows_are_split_then_folded_back(self):
        old = {"messages": [{"role": "user", "content": "You are the assistant.\n\nTask: x"}, {"role": "assistant", "content": "a"}], "kind": "task"}
        self.assertEqual("You are the assistant.\n\nTask: x", g3.to_gemma3(old)["messages"][0]["content"])

    def test_loss_only_on_the_right_turns_with_the_gemma3_template(self):
        r = g3.to_gemma3(ROW)
        ids, lab = encode(Gemma3Tok(), r["messages"], r["weights"], 10_000)
        self.assertEqual("CALL<end_of_turn>\nDONE<end_of_turn>\n", "".join(chr(i) for i, l in zip(ids, lab) if l))

    def test_worker_selection(self):
        rows = [dict(ROW, source=s) for s in ("team_worker", "team_retry", "team_nudge", "team_skill", "team_plan", "team_judge", "replay")]
        rows.append({"messages": [{"role": "user", "content": "q"}, {"role": "assistant", "content": '{"tool":"createBox","w":1,"d":1,"h":1}'}], "source": "replay", "kind": "task"})
        rows.append({"messages": [{"role": "user", "content": "q"}, {"role": "assistant", "content": '{"name":"P1"}'}], "source": "replay", "kind": "right"})
        got = [r["source"] + ":" + r.get("kind", "") for r in g3.worker_rows(rows)]
        self.assertEqual(["team_worker:", "team_retry:", "team_nudge:", "team_skill:", "replay:task"], got)

    def test_kernel_copy_is_identical(self):
        k = os.path.join(HERE, "..", "stage5", "kernel_worker.py")
        self.assertEqual(g3.block(os.path.join(HERE, "..", "stage5", "multiturn.py")), g3.block(k))


if __name__ == "__main__":
    unittest.main()
