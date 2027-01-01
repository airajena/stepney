"""Early model of Stepney's switch, ceiling and merge. Not product code.

It plays random crashes, freezes, late messages and retries on a simulated clock (ms), then checks
guarantees G1 to G5. Same seed, same run. The Java simulation tests will replace it.

    python switchover_model.py VERSION FIRST_SEED LAST_SEED

VERSION is "full" (the design) or a design with one safety rule removed:
    nowait       the referee does not wait before starting the backup
    nowaitback   the same, when the main bank takes over again
    nohold       the main bank answers a big payment before the backup has stored it
    nolimit      no spending limit in the backup while its information is not covered
    earlycover   "covered" is declared as soon as the link is back, without the wait
    keepcover    the main bank stops holding answers without telling anybody first
    earlyrefill  the limit is refilled when the merge ends, not when the new balance arrives
    nodedupe     the merge does not recognise records it has already applied
    notombstone  an undo for an unknown payment is not remembered
    keepmain     the merge keeps a main bank approval although the shop was told no
    backupwins   the merge always believes the backup, and ignores the number of the try
    nomark       a bank repeats an old answer without saving the number of the new try
    nofence      no extra database lock against late approvals (makes no difference, so the design has none)
Add "+" (for example "full+") for the harsh setting: slow updates, a quick second outage, more freezes.
Most messages take milliseconds, a few take up to 15 seconds.
"""
import heapq, random, sys, collections
P, D, MARGIN, RENEW = 3000, 2000, 500, 500
INF = 10**12
class Sim:
    def __init__(s, seed, br=''):
        s.r = random.Random(seed); s.br = br; s.q = []; s.n = 0; s.now = 0
        r = s.r; s.L = r.choice([200, 500, 1000]); s.lag = r.choice([20, 300, 3000, 20000])
        s.A = 6; s.hard = br.endswith('+'); s.br = br.rstrip('+'); s.bad = []; s.END = 150000
        s.auth = ('MAIN', 1, 'COVERED')   # phase, term, cover: COVERED, UNCOVERED or REJOINING
        s.pause = collections.defaultdict(list); s.dead = []
        # main bank database
        s.bal = {a: r.choice([0, 300, 1000, 4000, 20000]) for a in range(s.A)}; s.init = dict(s.bal)
        if s.hard: s.lag = r.choice([3000, 9000, 20000]); s.bal = {a: r.choice([600, 1000, 1500, 4000]) for a in range(s.A)}; s.init = dict(s.bal)
        s.mpay = {}; s.ver = {a: 0 for a in range(s.A)}; s.spent = dict(s.ver); s.seen = dict(s.ver); s.cut = []; s.since = 0; s.mseq = {a: 0 for a in range(s.A)}; s.fence = 1; s.outbox = []
        # backup database
        s.view = {a: (s.bal[a], 0, 0) for a in range(s.A)}  # balance, version, merged seq
        s.used = {a: 0 for a in range(s.A)}; s.dec = {a: [] for a in range(s.A)}; s.bpay = {}; s.known = {}; s.sealed = True
        s.permit = {}   # node -> (phase, term, valid until)
        s.net = {}; s.back_at = None; s.stats = collections.Counter()
    def at(s, t, f, *a, node=None):
        s.n += 1; heapq.heappush(s.q, (t, s.n, node, f, a))
    def lat(s): 
        x = s.r.random()
        return s.r.choice([5, 20, 50, 200]) if x < .96 else s.r.randint(500, 3500) if x < .985 else s.r.randint(3500, 15000)
    def run(s):
        r = s.r; t = 0
        for c in range(2):                       # two outages in one run
            tc = t + (r.randint(2000, 6000) if s.hard else r.randint(8000, 14000)); kind = r.choice(['crash', 'freeze', 'cutoff'])
            s.stats[kind] += 1; s.at(tc + 2999, s.note)
            back = tc + r.randint(9000, 30000)   # main is alive again
            if kind == 'crash': s.dead.append((tc, back))
            if kind == 'freeze':
                for m in ('m0', 'm1'): s.pause[m].append((tc, tc + r.randint(2000, 14000)))
            s.at(tc + 3000, s.close_main)
            t = max(back, tc + 12000) + r.randint(500, 8000); s.at(t, s.give_back)
            t += 8000 if r.random() < .5 else 300
        s.END = t + 30000
        for node in ('r0', 'r1', 'm0', 'm1', 'b0', 'b1'):
            for _ in range(14 if s.hard and node[0] == 'm' else 5):
                x = r.randint(0, t); s.pause[node].append((x, x + r.randint(100, 7000)))
            s.at(0, s.renew, node, node=node)
        for i in range(260): s.at(r.randint(0, t), s.pay, i, r.randrange(s.A), r.choice([50, 100, 200, 400]), 0)
        s.at(0, s.publish); s.at(0, s.cover)
        for _ in range(3): x = r.randint(0, t); s.cut.append((x, x + r.randint(500, 15000)))   # main cannot reach the backup
        while s.q:
            t_, _, node, f, a = heapq.heappop(s.q); s.now = max(s.now, t_)
            if s.now > s.END + 400000: s.bad.append('did not finish'); break
            if node:
                hold = max([e for b, e in s.pause[node] if b <= t_ < e], default=0)
                if hold: s.at(hold, f, *a, node=node); continue
                if node[0] == 'm' and any(b <= t_ < e for b, e in s.dead):
                    if f == s.renew: s.at(max(e for b, e in s.dead if b <= t_ < e), f, *a, node=node)
                    continue
            f(*a)
        s.check(); return s
    # --- referee and permits
    def renew(s, node):
        if s.now < s.END + 200000: s.at(s.now + RENEW, s.renew, node, node=node)
        st = s.now; s.at(st + s.r.randint(1, 60), s.readauth, node, st)      # linearizable read
    def readauth(s, node, st): s.at(s.now + s.r.randint(1, 60), s.gotauth, node, st, s.auth, node=node)
    def gotauth(s, node, st, v):
        old = s.permit.get(node)
        if not old or old[3] <= st: s.permit[node] = (v[0], v[1], st + P, st, v[2])
    def ok(s, node, phase):
        p = s.permit.get(node); return p and p[0] == phase and s.now <= p[2] and p[1]
    def note(s): s.stats['takeover ' + s.auth[2]] += 1
    def close_main(s):
        s.auth = ('CLOSING', s.auth[1], s.auth[2]); w = 0 if s.br == 'nowait' else P + D + MARGIN
        s.at(s.now + s.r.randint(1, 60) + w, s.open_backup)
    def open_backup(s): s.auth = ('BACKUP', s.auth[1] + 1, s.auth[2]); s.sealed = False; s.back_at = s.now
    def give_back(s):
        if s.auth[0] != 'BACKUP': s.at(s.now + 500, s.give_back); return
        if any(b <= s.now < e for b, e in s.dead): s.at(s.now + 500, s.give_back); return
        if s.br != 'nofence': s.fence = s.auth[1] + 1
        for a in range(s.A): s.merge(a, s.r.randint(0, len(s.dec[a])))       # catch-up, partial
        s.auth = ('CLOSING', s.auth[1], s.auth[2]); s.sealed = True
        s.at(s.now + (5 if s.br == 'nowaitback' else max(D + MARGIN, s.r.randint(5, 4000))), s.finish)
    def finish(s):
        for a in range(s.A):
            s.merge(a, len(s.dec[a]))
            if s.r.random() < .5 and s.br != 'nodedupe': s.merge(a, len(s.dec[a]), again=True)
            if s.br == 'nodedupe': s.merge(a, len(s.dec[a]), again=True)
            if s.bal[a] < -s.L: s.bad.append('G2 overspend above limit')
            if s.br == 'earlyrefill': s.used[a] = 0
        s.auth = ('MAIN', s.auth[1] + 1, 'UNCOVERED'); s.since = s.now; s.back_at = None
    def linked(s): return not any(b <= s.now < e for b, e in s.cut + s.dead)
    def cover(s):                                # the referee decides if the backup may rely on its balances
        if s.now < s.END + 200000: s.at(s.now + 250, s.cover)
        if s.auth[0] != 'MAIN' or any(b <= s.now < e for b, e in s.dead): return      # only a living main bank can ask
        up, c = s.linked(), s.auth[2]
        if up and c == 'UNCOVERED': s.since = s.now; s.auth = s.auth[:2] + ('REJOINING',)
        elif not up and c == 'REJOINING': s.auth = s.auth[:2] + ('UNCOVERED',)
        elif not up and c == 'COVERED':
            if s.now - s.since > 1000: s.auth = s.auth[:2] + ('UNCOVERED',)
        elif c == 'COVERED': s.since = s.now
        elif (s.br == 'earlycover' or s.now - s.since > P + D + MARGIN) and (s.br == 'earlycover' or all(s.spent[a] - s.seen[a] <= s.L for a in s.seen)):
            s.auth = s.auth[:2] + ('COVERED',); s.since = s.now; s.stats['covered again'] += 1
    # --- main bank
    def undo_main(s, i, a):
        p = s.mpay.get(i)
        if p and p[0] == 'YES': s.bal[a] += p[2]
        if s.br != 'notombstone' or p: s.mpay[i] = ('UNDONE', a, 0, INF, 0)
    def changed(s, a, i=None, ans=None):
        s.ver[a] += 1; s.outbox.append((s.now + s.lag, s.update(a, i, ans)))
    def update(s, a, i=None, ans=None): return a, s.bal[a], s.ver[a], s.mseq[a], i, ans, s.spent[a]
    def merge(s, a, upto, again=False):
        for q, (typ, i, amt, k) in enumerate(s.dec[a][:upto], 1):
            if q <= s.mseq[a] and not (again and s.br == 'nodedupe'): continue
            p = s.mpay.get(i)
            if s.br == 'nodedupe' and typ == 'YES': s.bal[a] -= amt; s.mpay[i] = ('YES', a, amt, k, 0)
            elif typ == 'UNDO': s.undo_main(i, a)
            elif not p or (p[0] != 'UNDONE' and (k > p[3] or s.br == 'backupwins')):      # the newest try decides
                if s.br == 'keepmain' and p and p[0] == 'YES': typ = 'YES'
                take = amt if typ == 'YES' else 0
                s.bal[a] += (p[2] if p else 0) - take; s.mpay[i] = (typ, a, take, k, 0)
            s.mseq[a] = max(q, s.mseq[a]); s.changed(a)
    def publish(s):
        if s.now < s.END + 200000: s.at(s.now + 20, s.publish)
        while s.outbox and s.outbox[0][0] <= s.now and s.linked(): s.store(s.outbox.pop(0)[1])
    def store(s, up):                            # the backup stores an update, then confirms it
        a, bal, v, ms, i, ans, spent = up
        if i is not None: s.known.setdefault(i, ans)
        if v > s.view[a][1]:
            s.view[a] = (bal, v, ms)
            if ms >= len(s.dec[a]) and s.auth[0] == 'MAIN': s.used[a] = 0
        s.at(s.now + s.r.randint(1, 40), s.confirmed, a, spent)
    def confirmed(s, a, spent):
        if s.linked(): s.seen[a] = max(s.seen[a], spent)
    def release(s, x, i, a, k, ans):             # a yes leaves only if the unseen spending stays inside the limit
        p = s.permit.get(x); free = p and (p[4] == 'UNCOVERED' or s.br == 'keepcover' and not s.linked()) or s.br == 'nohold'
        if ans != 'YES' or free or s.mpay[i][4] - s.seen[a] <= s.L: s.at(s.now + s.r.randint(1, 80), s.leave, x, i, k, ans, node=x); return
        if s.linked() and s.mpay[i][0] == 'YES': s.stats['held'] += 1; s.at(s.now + s.r.randint(1, 20), s.push, s.update(a, i, ans))
        if s.now < s.net[i]['t0'] + D: s.at(s.now + 50, s.release, x, i, a, k, ans, node=x)
    def push(s, up):
        if s.linked(): s.store(up)
    # --- payment path
    def pay(s, i, a, amt, k):
        s.net[i] = dict(a=a, amt=amt, k=k, t0=s.now, word=None); s.stats['tries'] += 1
        x = 'r%d' % s.r.randrange(2); s.at(s.now + s.lat(), s.route, x, 'PAY', i, a, amt, k, node=x)
        s.at(s.now + D + 1, s.timeout, i, k)
    def timeout(s, i, k):
        n = s.net[i]
        if n['word'] or n['k'] != k: return
        if k < s.r.choice([2, 6]): s.pay(i, n['a'], n['amt'], k + 1)
        else: n['word'] = 'UNDO'; s.send_undo(i)
    def send_undo(s, i):
        n = s.net[i]
        if n.get('acked'): return
        x = 'r%d' % s.r.randrange(2); s.at(s.now + s.lat(), s.route, x, 'UNDO', i, n['a'], n['amt'], 0, node=x); s.at(s.now + 2500, s.send_undo, i)
    def route(s, node, typ, i, a, amt, k):
        for phase, b in (('MAIN', 'm'), ('BACKUP', 'b')):
            if s.ok(node, phase):
                x = b + str(s.r.randrange(2)); s.at(s.now + s.lat(), s.start, x, phase, typ, i, a, amt, k, node=x); return
    def start(s, x, phase, *req):
        term = s.ok(x, phase)
        if term: s.at(s.now + s.r.randint(1, 80), s.commit, x, term, *req, node=x)      # a pause can fall in this gap
    def commit(s, x, term, typ, i, a, amt, k):
        if x[0] == 'm':
            if s.fence > term: return
            if typ == 'UNDO': s.undo_main(i, a); s.changed(a); ans = 'ACK'
            else:
                if i not in s.mpay:
                    y = amt <= s.bal[a]; s.spent[a] += amt if y else 0; s.mpay[i] = ('YES' if y else 'NO', a, amt if y else 0, k, s.spent[a])
                    if y: s.bal[a] -= amt
                    s.changed(a, i, s.mpay[i][0])
                elif k > s.mpay[i][3] and s.br != 'nomark': s.mpay[i] = s.mpay[i][:3] + (k, s.mpay[i][4])
                s.release(x, i, a, k, s.mpay[i][0]); return
        else:
            if s.sealed: return
            if typ == 'UNDO':
                if s.bpay.get(i, [0])[0] != 'UNDONE':
                    if s.bpay.get(i, [0])[0] == 'YES': s.used[a] -= amt
                    s.bpay[i] = ('UNDONE', INF); s.dec[a].append(('UNDO', i, amt, INF))
                ans = 'ACK'
            else:
                if i not in s.bpay:
                    if i in s.known: ans = s.known[i]; s.at(s.now + s.lat(), s.answer, 'b', i, k, ans, node='r0'); return
                    bal, _, ms = s.view[a]; un = 0; st = {}
                    for t_, j, m, _ in s.dec[a][ms:]: st[j] = m if t_ == 'YES' else 0
                    y = amt <= bal - sum(st.values()) and (s.br == 'nolimit' or s.auth[2] == 'COVERED' or s.used[a] + amt <= s.L)
                    s.bpay[i] = ('YES' if y else 'NO', k); s.dec[a].append((s.bpay[i][0], i, amt, k)); s.used[a] += amt if y else 0
                elif k > s.bpay[i][1] and s.br != 'nomark':       # same answer to a newer try: save that too
                    s.bpay[i] = (s.bpay[i][0], k); s.dec[a].append((s.bpay[i][0], i, amt, k))
                ans = s.bpay[i][0]
        s.at(s.now + s.r.randint(1, 80), s.leave, x, i, k, ans, node=x)                # and in this one
    def leave(s, x, i, k, ans): s.at(s.now + s.lat(), s.answer, x[0], i, k, ans)
    def answer(s, b, i, k, ans):
        n = s.net[i]
        if ans == 'ACK': n['acked'] = True; return
        if n['word'] or n['k'] != k or s.now > n['t0'] + D: return
        if b == 'm' and s.back_at is not None: s.bad.append('G1 old bank answered')
        if b == 'b' and s.auth[0] == 'MAIN': s.bad.append('G1 backup answered after return')
        n['word'] = ans if ans != 'UNDONE' else 'NO'; s.stats['answer ' + b + ' ' + n['word']] += 1
    def check(s):
        for i, n in s.net.items():
            st = s.mpay.get(i, ('NONE',))[0]
            if (st == 'YES') != (n['word'] == 'YES'): s.bad.append('G3/G5 books %s, shop told %s' % (st, n['word']))
        for a in range(s.A):
            if s.bal[a] != s.init[a] - sum(p[2] for p in s.mpay.values() if p[1] == a and p[0] == 'YES'): s.bad.append('G4 balance wrong')
        s.over = max(0, -min(s.bal.values()))
if __name__ == '__main__':
    br, lo, hi = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]); br = br.replace('full', '')
    c = collections.Counter(); st = collections.Counter(); runs = 0; first = {}
    for seed in range(lo, hi):
        x = Sim(seed, br).run(); st += x.stats; runs += bool(x.bad); st['runs with some overspend'] += x.over > 0
        for b in set(x.bad): c[b] += 1; first.setdefault(b, seed)
    print(sys.argv[1], '| seeds', hi - lo, '| failing', runs, '|', dict(c), '| first seeds', first)
    if not br.rstrip('+'): print('   ', dict(st))
