// Keeps Genie's log in a fixed size without losing the cause (owner 2026-12-11: the phone log held only the last 2000 of
// 3997 lines, so Genie's own error before the QNN teardown was cut). Keeps the first `head` lines, every error/warning line
// (Genie level 1/2, up to `keepErr`), and the last `tail` lines, in time order, with one line that says how many were cut.
#pragma once
#include <cstddef>
#include <cstdint>
#include <deque>
#include <string>
#include <vector>
class SsLogKeep {
public:
    SsLogKeep(size_t head = 400, size_t tail = 1600, size_t keepErr = 500) : headN(head), tailN(tail), errN(keepErr) {}
    /** owner 2026-12-11 12:33 UTC: the whole log, no line cut, so the real cause is read instead of guessed. */
    static SsLogKeep all() { return SsLogKeep(SIZE_MAX, 0, 0); }
    /** Our own line (which Genie call, its status, its time), kept in order with Genie's lines. */
    void note(const std::string& text) { ++count; Line l{0, "SS " + text}; if (headL.size() < headN) headL.push_back(l); else tailL.push_back(l); }
    void add(int level, const std::string& text) {
        ++count;
        Line l{level, "L" + std::to_string(level) + " " + text};
        if (headL.size() < headN) { headL.push_back(l); return; }
        tailL.push_back(l);
        if (tailL.size() > tailN) {
            Line old = tailL.front(); tailL.pop_front();
            if (old.level >= 1 && old.level <= 2 && midL.size() < errN) midL.push_back(old); else ++cut;
        }
    }
    std::string dump() const {
        std::string r;
        for (auto& l : headL) { r += l.text; r += '\n'; }
        if (cut) r += "--- " + std::to_string(cut) + " lines cut (only L1/L2 kept between head and tail) ---\n";
        for (auto& l : midL) { r += l.text; r += '\n'; }
        for (auto& l : tailL) { r += l.text; r += '\n'; }
        return r;
    }
    size_t total() const { return count; }
    void clear() { headL.clear(); midL.clear(); tailL.clear(); count = 0; cut = 0; }
private:
    struct Line { int level; std::string text; };
    size_t headN, tailN, errN, count = 0, cut = 0;
    std::vector<Line> headL, midL;
    std::deque<Line> tailL;
};
