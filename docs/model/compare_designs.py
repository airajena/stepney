"""Early estimate: what does each backup design save, and what does it risk? Not product code.

One outage is replayed against four backup designs. Customers, balances and payments are invented, so only the
comparison between designs means something, never a single number.

    python compare_designs.py

A good payment is one that a bank with perfect information would have approved.
All amounts are rupees. "late" is how old the backup's balances are when the main bank crashes.
"""
import random
CUSTOMERS, WARMUP = 20000, 600

def traffic(seed, short, minutes):
    """Balances, and payments in time order. Time 0 is the crash."""
    r = random.Random(seed); bal = []; pays = []
    for c in range(CUSTOMERS):
        bal.append(int(r.uniform(0, 1000)) if r.random() < short else int(r.lognormvariate(9.9, 1.0)))  # median 20,000
        t = -WARMUP
        while True:
            t += r.expovariate(1 / 900)                                     # one payment in 15 minutes
            if t > minutes * 60: break
            pays.append((t, c, max(1, int(r.lognormvariate(5.7, 1.1)))))    # median 300, one in ten above 1,200
    for c in range(20):                                                     # 20 people who know about the gap:
        bal[c] = 50000                                                      # they empty the account just before
        pays += [(-.05, c, 50000), (30, c, 50000)]                          # the crash, and try it again after it
    return bal, sorted(pays)

def outage(data, late, design, limit):
    bal0, pays = data
    true, view, unseen = list(bal0), list(bal0), [0] * len(bal0)
    for t, c, amt in pays:                                                  # before the crash the main bank decides
        if t < 0 and amt <= true[c]:
            true[c] -= amt
            if t < -late: view[c] -= amt                                    # the normal way, a little late
            elif design == 'stepney' and unseen[c] + amt > limit:           # held until the backup has stored it
                view[c] = true[c]; unseen[c] = 0
            else: unseen[c] += amt
    perfect, used = list(true), [0] * len(true); good = saved = 0
    for t, c, amt in pays:
        if t < 0: continue
        ok = amt <= perfect[c]
        if ok: perfect[c] -= amt; good += 1
        yes = {'none': False, 'blind': used[c] + amt <= limit, 'capped': used[c] + amt <= min(limit, view[c]),
               'trusting': used[c] + amt <= view[c], 'stepney': used[c] + amt <= view[c]}[design]
        if yes: used[c] += amt; saved += ok
    over = [max(0, u - b) for u, b in zip(used, true)]
    return 100 * saved / good, sum(over), max(over)

def row(name, late=1, short=.05, minutes=10, limit=2000, seeds=3):
    out = []
    data = [traffic(s, short, minutes) for s in range(seeds)]
    for d, l in (('blind', 500), ('trusting', 0), ('capped', limit), ('stepney', limit)):
        x = [outage(t, late, d, l) for t in data]
        out.append('%5.1f%% %8d %6d' % (sum(a[0] for a in x) / seeds, sum(a[1] for a in x) / seeds, max(a[2] for a in x)))
    print('%-22s | %s' % (name, ' | '.join(out)))

if __name__ == '__main__':
    print('each cell: good payments saved, total overspend, worst account')
    print('%-22s | %-22s | %-22s | %-22s | %s' % ('', 'A fixed 500, no balance', 'B old balance only', 'C balance and limit', 'Stepney'))
    for v in (.1, 1, 10, 60, 300): row('late %s s' % v, late=v)
    for v in (.01, .05, .2, .5): row('short of money %d%%' % (v * 100), short=v, late=60)
    for v in (500, 1000, 2000, 5000, 10000): row('limit %d' % v, limit=v, late=60)
    for v in (1, 10, 60): row('outage %d min' % v, minutes=v, late=60)
    print('\nshare of normal payments that must wait for the backup, by limit and by how late updates are')
    bal, pays = traffic(0, .05, 0)
    for limit in (500, 1000, 2000, 5000, 10000):
        out = []
        for late in (.1, 1, 10, 60):
            seen, n, w = {}, 0, 0
            for t, c, amt in pays:
                recent = [(x, m) for x, m in seen.get(c, []) if x > t - late]
                n += 1
                if sum(m for _, m in recent) + amt > limit: w += 1; recent = []
                else: recent.append((t, amt))
                seen[c] = recent
            out.append('%5.1f%%' % (100 * w / n))
        print('limit %-16d | %s' % (limit, '  '.join(out)))
