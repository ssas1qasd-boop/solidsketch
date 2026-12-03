#!/usr/bin/env python3
"""User guide chapter "AI assistant: several agents at once" from one emulator run of plan ag (owner 2026-12-02).

Usage: python3 scripts/ai_guide.py <emulator-out dir> <out dir, e.g. docs/guide/ai> <run id>
Reads the run's screen recording pieces (ss-rec-NN.mp4, rec-start.txt), run.log and the app's traces (ai-run-1.json,
ai-undo.json, ai-run-2.json: device wall clock ms). Writes:
  recording.mp4  the pieces joined at real speed, from 1 s before the ⋮ menu of run 1 to the end of run 2 (only the head
                 before the menu is left out)
  shots/NN_name.png  single 1080 px stills taken from that recording at the logged moments
  STEPS.md       the chapter text
"""
import datetime, json, os, re, subprocess, sys

LAT = 0.5  # s from starting screenrecord until it records


def sh(*a):
    return subprocess.run(a, check=True, capture_output=True, text=True).stdout


def dur(f):
    return float(sh('ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f).strip())


def main(run, out, run_id):
    os.makedirs(os.path.join(out, 'shots'), exist_ok=True)
    tr1 = json.load(open(os.path.join(run, 'ai-run-1.json')))
    und = json.load(open(os.path.join(run, 'ai-undo.json')))
    tr2 = json.load(open(os.path.join(run, 'ai-run-2.json')))
    log = open(os.path.join(run, 'run.log')).read().splitlines()
    day = datetime.datetime.fromtimestamp(tr1['events'][0]['t'] / 1000, datetime.timezone.utc).date()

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

    ev1 = tr1['events']; ev2 = tr2['events']
    def first(evs, kind, **kw):
        return next(e for e in evs if e['kind'] == kind and all(e.get(k) == v for k, v in kw.items()))
    t_menu = first(ev1, 'menu')['t']
    head = vt(t_menu) - 1.0
    end_ms = first(ev2, 'all-done')['t'] + 10000
    total = vt(end_ms) - head

    # the recording: pieces joined, re-timed to 30 fps (real speed), the head before the menu left out
    lst = os.path.join(out, '.pieces.txt')
    with open(lst, 'w') as f:
        for p in pieces: f.write(f"file '{os.path.abspath(os.path.join(run, p))}'\n")
    rec = os.path.join(out, 'recording.mp4')
    sh('ffmpeg', '-v', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', lst, '-ss', f'{head:.2f}', '-t', f'{total:.2f}',
       '-vf', 'fps=30,tpad=stop_mode=clone:stop_duration=15,format=yuv420p', '-c:v', 'libx264', '-crf', '23', '-preset', 'veryfast', '-movflags', '+faststart', rec)
    os.remove(lst)

    def T(ms):  # time in recording.mp4
        return vt(ms) - head

    # the stills: (file, device ms, what)
    shots = []
    def shot(name, ms, what):
        shots.append((name, ms, what))
    shot('menu', t_menu + 1000, 'The ⋮ menu with "AI assistant"')
    shot('empty_chat', first(ev1, 'chat-open')['t'] + 1300, 'The empty chat')
    shot('request_typed', first(ev1, 'typed')['t'] + 1000, 'The request typed')
    shot('request_sent_planning', first(ev1, 'send')['t'] + 700, 'Request sent, "Planning the agents…"')
    split = first(ev1, 'split')['t']
    shot('reply_three_chips', split + 1200, 'The reply: one chip per agent')
    shot('agents_flying', split + 2200 + 550, 'The agents fly to their targets')
    turns1 = [e for e in ev1 if e['kind'] == 'turn']
    fins0 = min(e['t'] for e in ev1 if e['kind'] == 'finished')
    fr = next((e for e in ev1 if e['kind'] == 'frame' and len(e['agents']) == 1 and split + 3500 < e['t'] < fins0 - 1500), None)
    if fr: shot('three_working_camera_on_agent_%d' % fr['agents'][0], fr['t'] + 1000, '"3 of 3 agents working at the same time", the camera on agent %d' % fr['agents'][0])
    fins = [e for e in ev1 if e['kind'] == 'finished']
    for e in fins:
        shot('agent_%d_done' % e['agent'], e['t'] + 900, 'Agent %d finished: %s' % (e['agent'], e['line']))
    alld = first(ev1, 'all-done')['t']
    shot('all_done_ticks', alld + 1500, 'All done: every agent with a tick')
    shot('chat_summary', alld + 4200, "The chat's summary, one line per agent")
    views = {m.group(2): m.group(1) for m in (re.match(r'\[(\d\d:\d\d:\d\d)\] guide view (\w+)', l) for l in log) if m}
    for v, label in (('front', 'front'), ('top', 'top'), ('iso', '3d')):
        if v in views: shot('result_' + label, epoch(views[v]) + 2600, 'The result from the %s' % ('3D view' if v == 'iso' else v))
    shot('after_undo', und['t'] + 2000, 'After one Undo: %s removed' % ', '.join(und['removed']))
    c = first(ev2, 'cancel')['t']
    shot('run2_before_cancel', c - 300, 'Run 2: agent 3 working, just before the long press')
    shot('run2_agent3_cancelled', c + 1200, 'Agent 3 cancelled (long press on its chip)')
    shot('run2_done', first(ev2, 'all-done')['t'] + 1500, 'Run 2 finished: agents 1 and 2 done, agent 3 cancelled')
    shot('run2_chat_summary', first(ev2, 'all-done')['t'] + 4200, "Run 2: the chat's summary")
    shots.sort(key=lambda s: s[1])
    files = []
    for i, (name, ms, what) in enumerate(shots, 1):
        fn = '%02d_%s.png' % (i, name)
        sh('ffmpeg', '-v', 'error', '-y', '-ss', f'{min(T(ms), total - 0.2):.2f}', '-i', rec, '-frames:v', '1', os.path.join(out, 'shots', fn))
        files.append((fn, T(ms), what))

    # ---- STEPS.md ----
    def bodies_table(bs):
        rows = ['| Body | Size x × y × z (mm) | Centre x, y (mm) | z (mm) | Volume (mm³) |', '| --- | --- | --- | --- | --- |']
        for b in bs:
            x0, y0, z0, x1, y1, z1 = b['bounds']
            rows.append('| %s | %.1f × %.1f × %.1f | %.1f, %.1f | %.1f to %.1f | %.1f |' % (b['name'], x1 - x0, y1 - y0, z1 - z0, (x0 + x1) / 2, (y0 + y1) / 2, z0, z1, b['volume']))
        return '\n'.join(rows)

    def rel(ms):
        return '%.1f s' % T(ms)

    t0 = first(ev1, 'send')['t']
    md = []
    w = md.append
    w('# AI assistant: several agents at once\n')
    w('This chapter follows one recorded run on the Android emulator (GitHub Actions run %s, plan `ag`). Every picture is a single '
      'frame of `recording.mp4` (1080 × 2400). Times are seconds in that recording.\n' % run_id)
    w('> **The emulator uses a scripted model, not Gemma.** The emulator has no Qualcomm NPU, so the app is given a test model '
      'that answers from a fixed script: the plan below and each agent\'s tool calls, each answer after %d ms of "thinking". Everything '
      'else is the real app: the chat, the plan check, the agents with their own conversations, the scheduler, the geometry '
      '(Manifold), the undo steps and the cancel.\n' % tr1['thinkMs'])
    w('On the phone, Gemma 4 E2B on the NPU writes the plan and the tool calls itself, so:\n'
      '- the plan\'s titles, sizes and positions are Gemma\'s own and can differ from run to run; when its plan is not valid, the chat says so and the request runs as one agent;\n'
      '- each model turn takes as long as Gemma needs (about 1 to 4 s for one JSON line at about 30 tokens/s), not a fixed %d ms;\n'
      '- each agent keeps its own conversation on the one loaded model (llama.cpp parallel sequences); the chat shows the memory each new conversation added.\n' % tr1['thinkMs'])
    w('## 1. Before: the model and the request\n')
    w('The request, typed in the chat exactly as:\n\n```\n%s\n```\n' % tr1['request'])
    w('The model before the request (the crankshaft, and the cube the test puts beside it):\n')
    w(bodies_table(tr1['before']) + '\n')
    w('## 2. The plan and the split\n')
    planev = first(ev1, 'plan')
    w('The request names 3 agents, so the assistant first asks the model for a plan (one model turn, %.1f s). The model returned:\n' % ((planev['t1'] - planev['t0']) / 1000))
    w('```json\n%s\n```\n' % json.dumps(json.loads(planev['answer']), indent=2))
    w('The app checked it (3 tasks as asked, at most 4, known tools, the named body exists, the regions are numbers) and made one agent per task:\n')
    w('| Agent | Title | Task | Tools | Target | Waits for |')
    w('| --- | --- | --- | --- | --- | --- |')
    for a in tr1['agents']:
        w('| %d | %s | %s | %s | %s | %s |' % (a['n'], a['title'], a['task'], ', '.join(a['tools']), a['target'], ', '.join('agent %d' % k for k in a['waitsFor']) or 'nobody'))
    w('\nEach agent gets its own conversation: a system prompt with the tools and only its own task and target. No agent sees '
      'another agent\'s task or results (checked by the test: %s).\n' % ('yes' if tr1['contextsApart'] else 'NO'))
    w('## 3. Each agent\'s work\n')
    for a in tr1['agents']:
        n = a['n']
        w('### Agent %d · %s\n' % (n, a['title']))
        w('| # | Tool call | Start | End | Result |')
        w('| --- | --- | --- | --- | --- |')
        k = 0
        for e in ev1:
            if e['kind'] == 'tool' and e['agent'] == n:
                k += 1
                w('| %d | `%s` | %s | %s | %s |' % (k, e['call'], rel(e['t0']), rel(e['t1']), e['result'].replace('|', '/')))
        fin = next((e for e in fins if e['agent'] == n), None)
        if fin: w('\nFinished at %s: %s. New bodies: %s. Changed bodies: %s.\n' % (rel(fin['t']), fin['line'], ', '.join(fin['created']) or 'none', ', '.join(fin['changed']) or 'none'))
    after = {b['name']: b for b in tr1['after']}
    before = {b['name'] for b in tr1['before']}
    w('What changed, measured on the bodies after the run:\n')
    w(bodies_table([b for b in tr1['after'] if b['name'] not in before or b['name'] == [a for a in tr1['agents'] if a['n'] == 2][0]['target']]) + '\n')
    def ctr(b): return ((b['bounds'][0] + b['bounds'][3]) / 2, (b['bounds'][1] + b['bounds'][4]) / 2)
    plate = next((after[nm] for e in fins if e['agent'] == 1 for nm in e['created'] if nm.startswith('Box')), None)
    pins = [after[nm] for e in fins if e['agent'] == 1 for nm in e['created'] if nm.startswith('Cylinder')]
    cube = after.get([a for a in tr1['agents'] if a['n'] == 2][0]['target'])
    if plate:
        x0, y0, z0, x1, y1, z1 = plate['bounds']; pc = ctr(plate)
        w('In words: **the base plate** %s is %.0f × %.0f × %.0f mm (x × y × z), its top at z = %.0f mm, centred at x %.0f, y %.0f. ' % (plate['name'], x1 - x0, y1 - y0, z1 - z0, z1, pc[0], pc[1]))
        for p_ in pins:
            c = ctr(p_)
            w('**Pin** %s: diameter %.0f mm, height %.0f mm, standing on the plate (z %.0f to %.0f) at %.0f, %.0f mm from the plate centre. ' % (
                p_['name'], p_['bounds'][3] - p_['bounds'][0], p_['bounds'][5] - p_['bounds'][2], p_['bounds'][2], p_['bounds'][5], c[0] - pc[0], c[1] - pc[1]))
    if cube:
        s_ = cube['bounds'][3] - cube['bounds'][0]; inner = s_ - 6
        w('\n\n**The cube** %s keeps its outside %.0f × %.0f × %.0f mm; hollowed to 3 mm walls it is closed and empty inside: %.0f³ − %.0f³ = %.0f mm³, '
          'the measured volume is %.0f mm³ (it was %.0f mm³). ' % (cube['name'], s_, s_, s_, s_, inner, s_ ** 3 - inner ** 3, cube['volume'],
            [b for b in tr1['before'] if b['name'] == cube['name']][0]['volume']))
    sph = sorted([b for b in tr1['after'] if b['name'].startswith('Sphere')], key=lambda b: b['bounds'][1])
    if len(sph) >= 2:
        gaps = ['%.1f' % ((sph[i + 1]['bounds'][1] + sph[i + 1]['bounds'][4]) / 2 - (sph[i]['bounds'][1] + sph[i]['bounds'][4]) / 2) for i in range(len(sph) - 1)]
        w('\n\n**The spheres**: diameters %s mm; centre spacing along y: %s mm.\n' % (', '.join('%.1f' % (s['bounds'][3] - s['bounds'][0]) for s in sph), ', '.join(gaps)))
    w('## 4. How the agents shared the one model\n')
    w('There is one model (one NPU on the phone), so it answers one agent at a time. Waiting agents take turns (a fair lock: first '
      'come, first served). As soon as an agent has its next tool call, the call runs on that agent\'s own thread while the model '
      'already thinks for the next agent, so geometry and thinking overlap.\n')
    w('| Turn | Agent | Start | End | The model answered |')
    w('| --- | --- | --- | --- | --- |')
    for i, e in enumerate(turns1, 1):
        w('| %d | %d | %s | %s | `%s` |' % (i, e['agent'], rel(e['t0']), rel(e['t1']), e['answer'].replace('|', '/')))
    waits = [e for e in ev1 if e['kind'] == 'waits']
    w('\nOverlapping targets: %s\n' % ('; '.join('agent %d waited for agent %d' % (e['agent'], e['for']) for e in waits) if waits else
      'none. The three targets (the plate\'s region, the cube, the spheres\' region) do not overlap, so all three agents worked at the same time.'))
    w('## 5. The result\n')
    w('Bodies before: %d. After: %d.\n' % (len(tr1['before']), len(tr1['after'])))
    w(bodies_table(tr1['after']) + '\n')
    for fn, t, what in files:
        if fn[3:].startswith('result_'): w('![%s](shots/%s)\n' % (what, fn))
    w('Each agent\'s changes are one undo step, named after the agent, in the order the agents finished: %s.\n' %
      ', '.join('"%s"' % s for s in tr1['historySteps'] if s.startswith('AI agent')))
    w('## 6. Undo\n')
    w('One Undo took back the step "%s": it removed %s (%d bodies before, %d after). It is one step: the undo list went from %d to %d '
      'done steps, and the other agents\' bodies stayed.\n' % (und['undone'], ', '.join(und['removed']) or 'nothing', len(und['before']), len(und['after']), und['stepsBefore'], und['stepsAfter']))
    w('## 7. Cancel\n')
    a3 = [a for a in tr2['agents'] if a['n'] == 3][0]
    done3 = [e for e in ev2 if e['kind'] == 'tool' and e['agent'] == 3]
    fin3 = next((e for e in ev2 if e['kind'] == 'finished' and e['agent'] == 3), None)
    w('The same request again (the second cube and the targets further out). A long press on agent 3\'s chip at %s cancelled it. '
      'Before that it had made: %s. Taken back: %s, so no sphere of run 2 is left. Agents 1 and 2 finished as before: %s.\n' % (
        rel(first(ev2, 'cancel')['t']), '; '.join('`%s` → %s' % (e['call'], e['result']) for e in done3) or 'nothing',
        ', '.join(fin3['created']) if fin3 and fin3['created'] else 'everything it made', '; '.join(a['line'] for a in tr2['agents'] if a['n'] != 3)))
    w('## 8. Timeline\n')
    w('| Time in the video | Step | Still |')
    w('| --- | --- | --- |')
    for fn, t, what in files:
        w('| %.1f s | %s | [%s](shots/%s) |' % (t, what, fn, fn))
    w('\n## Files\n')
    w('- `recording.mp4`: the screen recording, real speed, %.0f s, from the ⋮ menu to the end of run 2 (the emulator records in 170 s pieces; they are joined without cuts).' % total)
    w('- `shots/`: the stills above, 1080 px wide, from the recording.')
    w('- `trace/`: the app\'s own logs of the run (every model turn and tool call with device times).')
    open(os.path.join(out, 'STEPS.md'), 'w').write('\n'.join(md) + '\n')
    os.makedirs(os.path.join(out, 'trace'), exist_ok=True)
    for f in ('ai-run-1.json', 'ai-undo.json', 'ai-run-2.json'):
        sh('cp', os.path.join(run, f), os.path.join(out, 'trace', f))
    print('recording %.1f s, %d stills' % (total, len(files)))


if __name__ == '__main__':
    main(*sys.argv[1:4])
