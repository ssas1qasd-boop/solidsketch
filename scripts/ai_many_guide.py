#!/usr/bin/env python3
"""User guide chapter "AI assistant, the new way: many agents on one model" from one emulator run of plan guide-many
(owner 2026-12-03).

Usage: python3 scripts/ai_many_guide.py <emulator-out dir> <out dir, e.g. docs/guide/ai-many> <run id>
Reads the run's screen recording pieces (ss-rec-NN.mp4, rec-start.txt), run.log and the app's traces (ai-many-1.json,
ai-undo.json, ai-many-2.json, ai-many-3.json: device wall clock ms). Writes:
  recording.mp4      the pieces joined at real speed, from 2 s before the first request to the end of the third
  shots/NN_name.png  single full-size stills taken from that recording at the logged moments
  STEPS.md           the chapter text
"""
import collections, datetime, json, os, re, subprocess, sys

LAT = 0.5  # s from starting screenrecord until it records


def sh(*a):
    return subprocess.run(a, check=True, capture_output=True, text=True).stdout


def dur(f):
    return float(sh('ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f).strip())


def kind_of(name):
    return re.sub(r'\s*\d+$', '', name)


def size_of(b):
    x0, y0, z0, x1, y1, z1 = b['bounds']
    return '%.0f × %.0f × %.0f' % (x1 - x0, y1 - y0, z1 - z0)


def main(run, out, run_id):
    os.makedirs(os.path.join(out, 'shots'), exist_ok=True)
    for f in os.listdir(os.path.join(out, 'shots')):
        os.remove(os.path.join(out, 'shots', f))
    tr = [json.load(open(os.path.join(run, 'ai-many-%d.json' % i))) for i in (1, 2, 3)]
    und = json.load(open(os.path.join(run, 'ai-undo.json')))
    log = open(os.path.join(run, 'run.log')).read().splitlines()
    day = datetime.datetime.fromtimestamp(tr[0]['events'][0]['t'] / 1000, datetime.timezone.utc).date()

    def epoch(hms):  # host clock (UTC) "HH:MM:SS(.fff)" of the run's day -> ms
        h, m, s = hms.split(':')
        d = datetime.datetime(day.year, day.month, day.day, int(h), int(m), tzinfo=datetime.timezone.utc)
        return int((d.timestamp() + float(s)) * 1000)

    pieces = sorted(f for f in os.listdir(run) if re.match(r'ss-rec-\d+\.mp4$', f))
    starts = [epoch(l.split()[1]) + LAT * 1000 for l in open(os.path.join(run, 'rec-start.txt')).read().split('\n') if l.strip()]
    durs = [dur(os.path.join(run, p)) for p in pieces]
    cum = [sum(durs[:i]) for i in range(len(durs))]

    def vt(ms):  # device ms -> seconds in the joined pieces
        p = max(i for i in range(len(starts)) if i == 0 or starts[i] <= ms)
        return cum[p] + (ms - starts[p]) / 1000.0

    def first(evs, kind, **kw):
        return next((e for e in evs if e['kind'] == kind and all(e.get(k) == v for k, v in kw.items())), None)

    E = [t['events'] for t in tr]
    head = vt(first(E[0], 'chat-open')['t']) - 2.0
    end_ms = first(E[2], 'end')['t'] + 4000
    total = vt(end_ms) - head

    # the recording: pieces joined, 30 fps, real speed, the part before the first request left out
    lst = os.path.join(out, '.pieces.txt')
    with open(lst, 'w') as f:
        for p in pieces: f.write(f"file '{os.path.abspath(os.path.join(run, p))}'\n")
    rec = os.path.join(out, 'recording.mp4')
    sh('ffmpeg', '-v', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', lst, '-ss', f'{head:.2f}', '-t', f'{total:.2f}',
       '-vf', 'fps=30,format=yuv420p', '-c:v', 'libx264', '-crf', '24', '-preset', 'veryfast', '-movflags', '+faststart', rec)
    os.remove(lst)

    def T(ms):
        return vt(ms) - head

    shots = []
    def shot(name, ms, what):
        if ms is not None: shots.append((name, ms, what))

    swipe = next((epoch(m.group(1)) for m in (re.match(r'\[(\d\d:\d\d:\d\d)\] guide strip swipe', l) for l in log) if m), None)
    for i, (t, ev) in enumerate(zip(tr, E), 1):
        n = t['count']['agents']
        r = 'r%d_' % i
        split = first(ev, 'split')['t']; alld = first(ev, 'all-done')['t']
        fins = sorted(e['t'] for e in ev if e['kind'] == 'finished')
        lang = 'Arabic' if re.search('[\u0600-\u06ff]', t['request']) else 'English'
        shot(r + 'chat_open', first(ev, 'chat-open')['t'] + 1200, 'Request %d: the chat open' % i)
        shot(r + 'request_typed_%d_agents' % n, first(ev, 'typed')['t'] + 1000, 'Request %d typed (%s): %s' % (i, lang, t['request']))
        shot(r + 'plan_one_chip_per_agent', split + 1300, 'The reply: "split into %d agents", one chip per agent' % n)
        shot(r + 'agents_flying', split + 2200 + 500, 'The chat closes; the agents fly out of the robot button to their places')
        shot(r + 'working_%d_of_%d' % (n, n), split + 4300, '"%d of %d agents working": all agents at once, markers grouped, the strip below' % (n, n))
        if i == 1:
            if swipe and swipe + 1800 < alld: shot(r + 'strip_scrolled', swipe + 1800, 'The strip scrolled with a finger (the working agents first)')
            fr = next((e for e in ev if e['kind'] == 'frame' and len(e['agents']) > 4 and split + 4800 < e['t'] < (fins[0] if fins else alld)), None)
            if fr: shot(r + 'camera_frames_whole_work_area', fr['t'] + 900, 'More than 4 agents working: the camera frames the whole work area (it follows single agents only for 1 to 4)')
        c = first(ev, 'cancel')
        if c:
            shot(r + 'agent_%d_before_cancel' % c['agent'], c['t'] - 400, 'Agent %d working, just before it is cancelled (long press on its chip)' % c['agent'])
            shot(r + 'agent_%d_cancelled' % c['agent'], c['t'] + 1300, 'Agent %d cancelled: a cross on its marker; its work is taken back' % c['agent'])
        if fins: shot(r + 'agents_finishing', fins[min(len(fins) - 1, len(fins) // 3)] + 600, 'Agents finishing: ticks on the groups (done / total under each)')
        shot(r + ('all_done_ticks' if not c else 'all_done_ticks_and_one_cross'), alld + 1500, 'All finished: every agent with a tick' + (', agent %d with a cross' % c['agent'] if c else ''))
        shot(r + 'chat_summary', alld + 3800, "The chat's summary, one line per agent")
        if i == 1: shot('undo_one_agent', und['t'] + 2000, 'One Undo: only the last finished agent\'s step (%s removed)' % ', '.join(und['removed']))
    shots.sort(key=lambda s: s[1])
    files = []
    for k, (name, ms, what) in enumerate(shots, 1):
        fn = '%02d_%s.png' % (k, name)
        sh('ffmpeg', '-v', 'error', '-y', '-ss', f'{min(max(T(ms), 0), total - 0.2):.2f}', '-i', rec, '-frames:v', '1', os.path.join(out, 'shots', fn))
        files.append((fn, T(ms), what, name))

    # ---- STEPS.md ----
    md = []
    w = md.append

    def kinds_table(bs):
        c = collections.Counter((kind_of(b['name']), size_of(b)) for b in bs)
        rows = ['| Kind | Size x × y × z (mm) | Count |', '| --- | --- | --- |']
        for (k, s), v in sorted(c.items()): rows.append('| %s | %s | %d |' % (k, s, v))
        return '\n'.join(rows)

    def fileref(name):
        f = next((f for f in files if f[3] == name), None)
        return '![%s](shots/%s)' % (f[2], f[0]) if f else ''

    w('# AI assistant, the new way: many agents on one model\n')
    w('This chapter follows one recorded run on the Android emulator (GitHub Actions run %s, plan `guide-many`). Every picture '
      'is a single full-size frame of `recording.mp4` (1080 × 2400). Times are seconds in that recording.\n' % run_id)
    w('> **The emulator uses a scripted TEST model, not Gemma.** The x86 emulator cannot run the engine (llama.cpp with the '
      'Hexagon NPU backend), so the app is given a test model that answers from a fixed script: the plan and each agent\'s tool '
      'calls, every answer after %d ms of "thinking", all agents at the same time. Everything else is the real app: the chat, '
      'reading the number of agents from the text, the planner check, the agents with their own conversations, the CPU pool '
      'for the geometry (Manifold), the markers, the strip, the camera, undo and cancel.\n>\n'
      '> **Speed and memory are not shown here.** On the phone, Gemma 4 E2B (GGUF, Q4_0) runs on llama.cpp: one copy of the '
      'model, one sequence per agent, all agents decoded in the same steps. How fast that is with 1 to 50 agents, and how much '
      'memory it takes, comes only from the phone benchmark (⋮ > Developer > Agents benchmark).\n' % 2500)
    w('See `COMPARE.md` for the old way (agents take turns, up to 4) against this one.\n')

    for i, t in enumerate(tr, 1):
        ev = t['events']
        split = first(ev, 'split')['t']
        w('## Request %d\n' % i)
        w('Typed in the chat exactly as:\n\n```\n%s\n```\n' % t['request'])
        c = t['count']
        w('**How the number was read** (by the app, from the text; never by the model): `AiCount` finds a number next to the word '
          'for agents ("agents", "وكيل", "وكلاء" …), in digits (English or Arabic) or in words; no number means one agent; more '
          'than 50 means 50 and the chat says so. Here: asked **%d**, agents **%d**%s.\n' % (c['asked'], c['agents'], ', capped at 50' if c['capped'] else ''))
        bot = [l for l in t['chat'] if l.startswith('bot:')]
        w('The chat\'s reply: %s\n' % ('; '.join('"%s"' % b[5:].split(' Agent ')[0].strip() for b in bot[:1]) or '(none)'))
        w('### The plan\n')
        w('The planner (one model turn) was asked for exactly %d tasks. Its answer, one task per agent, each in its own region of '
          'the grid beside the model (regions 160 mm, 180 mm apart, so no agent waits for another):\n' % c['agents'])
        rows = ['| Agent | Title | Tools | Target | Waits for |', '| --- | --- | --- | --- | --- |']
        for a in t['agents']:
            rows.append('| %d | %s | %s | %s | %s |' % (a['n'], a['title'], ', '.join(a['tools']), a['target'], ', '.join(map(str, a['waitsFor'])) or '-'))
        w('\n'.join(rows) + '\n')
        w('<details><summary>The planner\'s answer (JSON)</summary>\n\n```json\n%s\n```\n</details>\n' % json.dumps(json.loads(t['plan']), ensure_ascii=False, indent=1))
        # model turns at the same time
        turns = [e for e in ev if e['kind'] == 'turn']
        pts = sorted([(e['t0'], 1) for e in turns] + [(e['t1'], -1) for e in turns])
        cur = mx = 0
        for _, d in pts: cur += d; mx = max(mx, cur)
        w('### The agents at work\n')
        w('%d model turns in all; at most **%d agents were waiting for the model at the same moment** (on the phone they are decoded '
          'together, in one batch per step). The geometry of all agents runs on a CPU thread pool (one thread per core).\n' % (len(turns), mx))
        for name in ('r%d_agents_flying' % i, 'r%d_working_%d_of_%d' % (i, c['agents'], c['agents']), 'r%d_strip_scrolled' % i,
                     'r%d_camera_frames_whole_work_area' % i, 'r%d_agent_7_before_cancel' % i, 'r%d_agent_7_cancelled' % i,
                     'r%d_agents_finishing' % i, 'r%d_all_done_ticks' % i, 'r%d_all_done_ticks_and_one_cross' % i):
            ref = fileref(name)
            if ref: w(ref + '\n')
        w('<details><summary>Every agent\'s tool calls and results (time = seconds in the recording)</summary>\n')
        tools = collections.defaultdict(list)
        for e in ev:
            if e['kind'] == 'tool': tools[e['agent']].append(e)
        for a in t['agents']:
            w('\n**Agent %d** · %s · %s · %s\n' % (a['n'], a['title'], a['state'], a['line']))
            rows = ['| Time | Call | Result |', '| --- | --- | --- |']
            for e in tools.get(a['n'], []):
                rows.append('| %.1f s | `%s` | %s%s |' % (T(e['t1']), e['call'], '' if e['ok'] else '✗ ', e['result']))
            if len(rows) == 2: rows.append('| - | (no tool call) | |')
            w('\n'.join(rows) + '\n')
        w('</details>\n')
        w('### The result\n')
        w('Bodies before: **%d**, after: **%d** (%+d).\n' % (len(t['before']), len(t['after']), len(t['after']) - len(t['before'])))
        new = [b for b in t['after'] if b['name'] not in {x['name'] for x in t['before']}]
        w('New bodies by kind and size:\n\n' + kinds_table(new) + '\n')
        summ = [l for l in t['chat'] if not l.startswith('you:') and not l.startswith('bot:')]
        if summ:
            lines = summ[-1].split('\n')
            w('The chat\'s summary (%d lines)%s:\n\n```\n%s\n```\n' % (len(lines), ', the first 12' if len(lines) > 12 else '', '\n'.join(lines[:12])))
        ref = fileref('r%d_chat_summary' % i)
        if ref: w(ref + '\n')
        cc = first(ev, 'cancel')
        if cc:
            a = next(a for a in t['agents'] if a['n'] == cc['agent'])
            w('**Cancel:** agent %d was cancelled %.1f s after the split by a long press on its chip; it ended as %s (%s) and the bodies it '
              'had made were taken back, so it added nothing.\n' % (cc['agent'], (cc['t'] - split) / 1000, a['state'], a['line']))
        if i == 1:
            w('## Undo\n')
            w('Each agent\'s changes are one undo step. One Undo after request 1 took back only the last finished agent (`%s`): '
              '%s removed; every other agent\'s bodies stayed.\n' % (und['undone'], ', '.join(und['removed'])))
            ref = fileref('undo_one_agent')
            if ref: w(ref + '\n')

    w('## Timeline\n')
    w('| Time | Step | Shot |\n| --- | --- | --- |')
    for fn, tt, what, _ in files:
        w('| %.1f s | %s | [%s](shots/%s) |' % (tt, what.replace('|', '·'), fn, fn))
    w('')
    w('## Files\n')
    w('- `recording.mp4`: the screen recording, real speed, %.0f s, from the first request to the end of the third (the emulator '
      'records in 170 s pieces; they are joined without cuts).' % total)
    w('- `shots/`: the stills above, full size (1080 × 2400), single frames of the recording, the debug overlay hidden.')
    w('- `trace/`: the app\'s own logs of the run (the request, how the number was read, the planner\'s prompt and answer, every '
      'agent\'s conversation, tool calls and results with device times, the bodies before and after).')
    open(os.path.join(out, 'STEPS.md'), 'w').write('\n'.join(md) + '\n')
    os.makedirs(os.path.join(out, 'trace'), exist_ok=True)
    for f in ('ai-many-1.json', 'ai-undo.json', 'ai-many-2.json', 'ai-many-3.json'):
        with open(os.path.join(run, f)) as a, open(os.path.join(out, 'trace', f), 'w') as b: b.write(a.read())
    print('\n'.join('%s %.1f %s' % (f[0], f[1], f[2]) for f in files))


if __name__ == '__main__':
    main(*sys.argv[1:4])
