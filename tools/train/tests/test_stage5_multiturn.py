"""Stage 5: a team conversation is trained on its right assistant turns only (weights 1); a wrong turn the app corrects
(weight 0), the system, the user turns and the tool results are context, never learned."""
import os, sys, unittest
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "stage5"))
from multiturn import spans, encode


class FakeTok:
    """A chat template like Gemma's: <turn>role\\ncontent<end>\\n per message; generation prompt = <turn>assistant\\n. One id per char."""
    def apply_chat_template(self, msgs, add_generation_prompt=False, tokenize=True):
        t = "".join(f"<turn>{m['role']}\n{m['content']}<end>\n" for m in msgs) + ("<turn>assistant\n" if add_generation_prompt else "")
        return [ord(c) for c in t]


MSGS = [{"role": "system", "content": "S"}, {"role": "user", "content": "Task: disc"}, {"role": "assistant", "content": "CLAIM"},
        {"role": "user", "content": "Tool error"}, {"role": "assistant", "content": "CALL"}, {"role": "user", "content": "Result"},
        {"role": "assistant", "content": "DONE"}]
W = [0, 0, 0, 0, 1, 0, 1]


class MultiTurn(unittest.TestCase):
    def test_only_weighted_assistant_turns_are_labelled(self):
        ids, lab = encode(FakeTok(), MSGS, W, 10_000)
        learned = "".join(chr(i) for i, l in zip(ids, lab) if l)
        self.assertEqual("CALL<end>\nDONE<end>\n", learned)
        self.assertNotIn("CLAIM", learned)

    def test_truncation_keeps_whole_spans_only(self):
        ids, lab = encode(FakeTok(), MSGS, W, 140)
        self.assertEqual(len(ids), len(lab)); self.assertLessEqual(len(ids), 140)
        learned = "".join(chr(i) for i, l in zip(ids, lab) if l)
        self.assertIn(learned, ("", "CALL<end>\n"))

    def test_rows_without_weights_learn_the_first_answer(self):
        msgs = MSGS[:3]
        ids, lab = encode(FakeTok(), msgs, None, 10_000)
        self.assertEqual("CLAIM<end>\n", "".join(chr(i) for i, l in zip(ids, lab) if l))

    def test_a_template_that_is_not_incremental_is_refused(self):
        class Bad(FakeTok):
            def apply_chat_template(self, msgs, add_generation_prompt=False, tokenize=True):
                return super().apply_chat_template(msgs, add_generation_prompt) + ([7] if len(msgs) % 2 else [])
        with self.assertRaises(SystemExit): spans(Bad(), MSGS, W)


if __name__ == "__main__":
    unittest.main()
