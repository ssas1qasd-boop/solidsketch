// Catches what libGenie writes to stderr (owner 2026-12-11 14:16 UTC). Genie reports the reason for GenieDialog_create -1
// only there: every catch in GenieDialog.cpp does std::cerr << e.what(), and QNN_ERROR is fprintf(stderr) off-Hexagon.
// Android sends stderr to /dev/null, so the phone log showed nothing after "Model Init complete". While the tap is on,
// fd 2 is a pipe; a reader thread hands each line to `sink`. stop() gives the old stderr back and delivers the last line.
#pragma once
#include <cstdio>
#include <functional>
#include <iostream>
#include <string>
#include <thread>
#include <unistd.h>
class SsStderrTap {
public:
    explicit SsStderrTap(std::function<void(const std::string&)> sink) : sink_(std::move(sink)) {
        int p[2];
        if (pipe(p) != 0) return;
        std::fflush(stderr); std::cerr.flush();
        saved_ = dup(2);
        if (saved_ < 0 || dup2(p[1], 2) < 0) { close(p[0]); close(p[1]); if (saved_ >= 0) close(saved_); saved_ = -1; return; }
        close(p[1]); rd_ = p[0];
        th_ = std::thread([this] { read_loop(); });
    }
    ~SsStderrTap() { stop(); }
    SsStderrTap(const SsStderrTap&) = delete; SsStderrTap& operator=(const SsStderrTap&) = delete;
    bool active() const { return saved_ >= 0; }
    void stop() {
        if (saved_ < 0) return;
        std::fflush(stderr); std::cerr.flush();
        dup2(saved_, 2); close(saved_); saved_ = -1;   // the pipe's last write end closes, the reader sees EOF
        if (th_.joinable()) th_.join();
        close(rd_); rd_ = -1;
    }
private:
    void read_loop() {
        std::string line; char b[4096];
        for (;;) {
            ssize_t n = read(rd_, b, sizeof b);
            if (n <= 0) break;
            for (ssize_t i = 0; i < n; ++i) {
                if (b[i] == '\n') { sink_(line); line.clear(); } else if (b[i] != '\r') line += b[i];
            }
        }
        if (!line.empty()) sink_(line);
    }
    std::function<void(const std::string&)> sink_;
    int saved_ = -1, rd_ = -1;
    std::thread th_;
};
