// Host test for ss_log_keep.h (owner 2026-12-11 phone log: only the LAST 2000 of 3997 Genie lines were kept, so Genie's own
// error before the QNN teardown was lost). Build: g++ -std=c++17 -I.. test_ss_log_keep.cpp && ./a.out
#include "ss_log_keep.h"
#include <cassert>
#include <cstdio>
#include <string>
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); ++fails; } } while (0)
int main() {
    SsLogKeep k(3, 4);                       // keep the first 3 and the last 4 lines
    for (int i = 0; i < 20; ++i) k.add(i == 7 ? 1 : (i == 9 ? 2 : 4), "line" + std::to_string(i));
    std::string d = k.dump();
    CHECK(d.find("L4 line0\n") == 0);                         // the first lines stay (Genie's config/start lines)
    CHECK(d.find("L4 line2\n") != std::string::npos);
    CHECK(d.find("L4 line3\n") == std::string::npos);         // middle verbose line dropped
    CHECK(d.find("L1 line7\n") != std::string::npos);         // error line in the middle is kept
    CHECK(d.find("L2 line9\n") != std::string::npos);         // warning line in the middle is kept
    CHECK(d.find("L4 line19\n") != std::string::npos);        // the last lines stay
    CHECK(d.find("L4 line16\n") != std::string::npos);
    CHECK(d.find("L4 line15\n") == std::string::npos);
    CHECK(d.find("line7") < d.find("line9") && d.find("line9") < d.find("line16"));   // time order
    CHECK(d.find("lines cut") != std::string::npos);          // the gap is visible
    CHECK(k.total() == 20);
    SsLogKeep s(3, 4); s.add(4, "a"); s.add(1, "b");       // short log: nothing cut, no gap line, no doubles
    CHECK(s.dump() == "L4 a\nL1 b\n");
    k.clear(); CHECK(k.total() == 0 && k.dump().empty());
    SsLogKeep e(2, 2); for (int i = 0; i < 6; ++i) e.add(1, "e" + std::to_string(i));   // error lines never doubled
    std::string ed = e.dump(); CHECK(ed.find("e3") == ed.rfind("e3") && ed.find("e5") == ed.rfind("e5"));
    // owner 2026-12-11 12:33 UTC: SsLogKeep::all() keeps EVERY line (the phone sends 4000+ per load), with our own call lines in order
    SsLogKeep a = SsLogKeep::all();
    a.note("call 2 createFromJson status 0");
    for (int i = 0; i < 50000; ++i) a.add(i % 7 == 0 ? 1 : 5, "v" + std::to_string(i));
    a.note("call 4 GenieDialog_create status -1");
    std::string ad = a.dump();
    CHECK(a.total() == 50002);
    CHECK(ad.find("lines cut") == std::string::npos);
    CHECK(ad.find("L5 v1\n") != std::string::npos && ad.find("L5 v25000\n") != std::string::npos && ad.find("L5 v49999\n") != std::string::npos);
    CHECK(ad.find("SS call 2") == 0 && ad.rfind("SS call 4 GenieDialog_create status -1\n") + 39 == ad.size());
    size_t nl = 0; for (char c : ad) nl += c == '\n'; CHECK(nl == 50002);
    std::printf(fails ? "ss_log_keep: %d FAILED\n" : "ss_log_keep: all passed%.0d\n", fails);
    return fails ? 1 : 0;
}
