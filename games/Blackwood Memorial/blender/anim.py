# The four Be The Monster kills. python anim.py rec <kill> records one; python anim.py bake puts them all on the timeline (kills.blend, kills.json)
from engine import *
import os
snd = lambda f, s: dict(f=f, type='sound', s=s)
def arms_goal(D, f, up, w, spread=.2, seed=3):
    """hands: hanging (up=0) to thrown up in front of them (up=1)"""
    g = {}
    for x, X in (('L', 1), ('R', -1)):
        a = vec(X * .27, D - .05, .9); b = vec(X * spread, D - .34, 1.53) + nz3(f, seed + X, 2) * .02
        g['W' + x] = (a.lerp(b, up), w); g['E' + x] = (vec(X * .34, D + .0, 1.14), w * .35)
    return g
def kicks(D, f, k, lift=0, seed=20):
    g = {}
    for x, X in (('L', 1), ('R', -1)):
        n = noise(f, seed + X, 2.0); g['A' + x] = (vec(X * (.1 + .05 * k), D + (.02 - .2 * n) * k + .01, .09 + lift + (.07 + .06 * noise(f, seed + 5 + X, 2.3)) * k), .22); g['T' + x] = (g['A' + x][0] + vec(0, -.13, -.05), .1)
    return g
def fade(g, k): return {a: (t, w * k) for a, (t, w) in g.items()}
def grips(F, doll, amt, spec):
    """survivor's hands holding on to the monster. spec: side -> (point a, point b, t)"""
    out = {}
    for x, (a, b, t) in spec.items(): w, d, n = victim_grip(a, b, t, doll.p['S' + x]); out[x] = (w, d, n, amt)
    return out
def thud(doll, st, ev, f):
    if 'thud' not in st and min(doll.p['N'].z, doll.p['P'].z + .02) < .16: st['thud'] = f; ev.append(dict(f=f, type='thud'))

def k_spine():
    D = .8; doll = Doll(D); rope = Rope(); cam = Cam(); st = {}; fr = []; RIP = 47; L = 172
    GR = head_grip('R', (.12, -.42, .9), (-.12, 1, .25))                    # over the crown, fingers down the back of the skull
    ev = [snd(1, 'scream'), snd(8, 'grab'), snd(28, 'strain'), snd(36, 'scream2'), snd(RIP, 'rip'), dict(f=RIP, type='blood', at='fx_neck', n=60, v=(0, -.4, 3.0), spread=1.3), dict(f=RIP, type='hurt', k=.7),
          dict(f=RIP + 2, type='spurt', at='fx_neck', dur=1.5, rate=42, v=(0, 0, 2.4)), dict(f=RIP + 5, type='blood', at='fx_spine', n=22, v=(0, 0, -.6), spread=.8),
          dict(f=RIP + 8, type='drip', at='fx_spine', dur=3.6, rate=11), dict(f=RIP + 4, type='drip', at='fx_head', dur=3.6, rate=8), snd(104, 'squelch'), snd(122, 'roar')]
    pos = Ch((8, (0, 0, 0)), (16, (0, -.03, .03)), (24, (.02, -.03, .05)), (32, (-.02, -.04, .08)), (42, (0, -.05, .12)), (RIP - 1, (0, -.04, .14)))
    ang = Ch((8, (-8, 0, 0)), (16, (-14, 0, -8)), (24, (-10, 5, 12)), (32, (-18, -4, -10)), (RIP - 1, (-26, 0, 0)))
    hold = Ch((RIP - 1, (0, 0, 0)), (RIP + 3, (.0, -.02, .34), 'out'), (62, (.05, -.05, .27)), (78, (.03, -.08, .24)), (90, (-.1, -.09, .27)), (100, (.13, -.09, .25)), (112, (-.02, -.1, .25)), (126, (.04, -.13, .28)), (150, (.03, -.12, .27)), (L, (.04, -.12, .26)))
    hang_ = Ch((RIP - 1, (-26, 0, 0)), (RIP + 4, (-44, 4, 8), 'out'), (64, (-4, 0, 4)), (78, (2, 0, -4)), (90, (0, -12, 16)), (100, (2, 13, -20)), (112, (0, -4, 6)), (126, (8, 0, 0)), (150, (4, 4, -8)), (L, (6, 2, -4)))
    cam.hit(8, .7, 5); cam.hit(RIP, 1.8, 7); cam.hit(122, .8, 18)
    for f in range(L + 1):
        F = Frame(); ripped = f >= RIP; g = E(f, 8, 14); fight = g * (1 - E(f, RIP, RIP + 2))
        if not ripped:
            lift = max(0, pos(f).z - .03)
            goals = stand(D, off=vec(noise(f, 3, 1.1) * .03 * fight, .0 + .04 * E(f, 0, 6), lift * .8), lean=-9 * E(f, 0, 6) - 4 * fight + noise(f, 4, 1.6) * 6 * fight, twist=noise(f, 6, 1.4) * 9 * fight, hpitch=-8 * E(f, 1, 7), w=.5 - .28 * fight, wh=.4)
            goals.update(kicks(D, f, fight, lift * .7) if fight > .05 else {})
            goals.update(arms_goal(D, f, E(f, 0, 7, 'out'), .32 * (1 - g)))
            natural = T4(vec(0, D, 0) + REST['H0'], rot(0)) @ T4(-REST['H0'], I3)
            Hm = natural @ T4(REST['H0'] + pos(f) + nz3(f, 60, 3) * .006 * fight, rot(*ang(f))) @ T4(-REST['H0'], I3)
            pins = {}
            if g > 0:
                cur = doll.parts()['head']; Hp = mlerp(cur, Hm, g); pins = {k: Hp @ REST[k] for k in HEAD}
            doll.neck_max = 1 + .75 * E(f, 26, RIP - 1, 'in')
        else:
            doll.headless = True; k = 1 - E(f, RIP + 3, RIP + 13); goals = fade(stand(D, off=vec(0, .02, -.1 * E(f, RIP, RIP + 10)), lean=-6, w=.4, wh=0), k); pins = {}
            if f == RIP: doll.kick({'N': (0, -.5, .9), 'SL': (0, -.4, .6), 'SR': (0, -.4, .6)})
            if f > 58: goals = lie((-.34, D + .3, .11), (-.75, 1, 0), (.1, 0, 1), .11 * E(f, 58, 72) * (1 - .7 * E(f, 88, 104)), knee=(.26, .05))
            if f == 56: doll.kick({'N': (-.1, 1.5, 0), 'NF': (-.1, 1.5, 0), 'SL': (0, 1.3, 0), 'SR': (0, 1.7, 0), 'P': (0, .3, 0)})
            if f in (92, 97, 118): doll.kick({'WL': (.3, 0, .9), 'KR': (0, 0, .8)})
        if 'arm' in st and fight > 0:      # they claw at the arm that has them
            S, e, w = st['arm']; SL, eL, wL = st['armL']; spec = {'L': (e, w, .66), 'R': (eL, wL, .7)}; hg = grips(F, doll, E(f, 9, 15) * (1 - E(f, RIP, RIP + 5)), spec)
            for x in 'LR': goals['W' + x] = (hg[x][0], .55 * hg[x][3])
        doll.step(goals, pins, damp=.985 if 'thud' not in st else .985 - .06 * E(f, st['thud'] + 4, st['thud'] + 20))
        P = doll.parts()
        if not ripped: H = P['head']; st['H'] = H.copy()
        else:
            q0 = st['H'].copy(); piv = q0 @ REST['H0']; dq = rot(*hang_(f)) @ rot(*hang_(RIP - 1)).transposed()
            H = T4(piv + hold(f), dq @ q0.to_3x3()) @ T4(-REST['H0'], I3)
        # your right hand has the skull, the left braces against the shoulder until it gives
        hr = phases(f, ready('R'), (0, 8, lambda f: GR.on(H), 'io', (.06, -.06, .05)))
        sh = P['chest'] @ vec(-.15, -.0, 1.475)
        brace = lambda f: aim_hand(sh + P['chest'].to_3x3() @ vec(-.01, -.1, .055), P['chest'].to_3x3() @ vec(.1, 1, -.12), P['chest'].to_3x3() @ vec(0, .15, 1), curls(26, 52, 5))
        shove = aim_hand(vec(-.16, .62, 1.42), (.1, .8, .6), (0, -.8, .5), curls(6, 10, 8))
        hl = phases(f, ready('L'), (1, 10, brace), (RIP + 3, RIP + 9, shove, 'out'), (62, 82, hang('L')))
        monster_arm(F, 'R', hr, (1.1, .15, 1.0 + .5 * E(f, RIP, RIP + 10))); monster_arm(F, 'L', hl, (-1.2, .0, .9)); st['arm'], st['armL'] = F.arm['R'], F.arm['L']
        (S, e, w), (SL, eL, wL) = F.arm['R'], F.arm['L']; amt = E(f, 9, 15) * (1 - E(f, RIP, RIP + 5)); hands = grips(F, doll, amt, {'L': (e, w, .66), 'R': (eL, wL, .7)}) if amt > 0 else None
        doll.headless = ripped; skull = H @ vec(0, .035, 1.56); out = max(0, min(.66, (skull - rope.line(P)[0]).length - .01)) if ripped else 0
        pts = rope.step(skull, out, P) if f >= RIP - 1 else None
        survivor(F, doll, hands, {x: 18 + 52 * amt for x in 'LR'}, headM=H, rope=pts if ripped else None)
        body(F, vec(0, 0, 0)); [monster_leg(F, x, foot_home(x, vec(0, 0, 0)), I3, vec(0, 0, 0)) for x in 'LR']
        hc = H @ HC; look = lerp(hc + vec(0, 0, -.06), hc + vec(0, 0, -.27), E(f, RIP, RIP + 14)); down = E(f, 130, 140) * (1 - E(f, 152, 162)); look = look.lerp(doll.p['N'].lerp(hc, .45), down)
        cam(F, f, look, pos=vec(0, -.03 * E(f, RIP, RIP + 12), .04 * E(f, RIP, RIP + 12)), shake=.16 * fight + .3 * E(f, 122, 124) * (1 - E(f, 134, 142)))
        thud(doll, st, ev, f)
        if f == RIP + 14: ev.append(dict(f=f + 8, type='pool', at='fx_neck', r=.55, grow=2.5))
        sc = scream(f, E(f, 1, 5) * (1 if not ripped else .45), 12) if f < RIP else {'VMouth': (1.1, 1, 2.4), 'VHeadStump': 1, 'VNeckStump': 1, 'VMouthBlood': (1, 1, E(f, RIP, RIP + 25))}
        fr.append(finish(F, sc))
    return fr, ev

def k_twist():
    D = .72; doll = Doll(D); cam = Cam(); st = {}; fr = []; SN = 37; LET = 60; L = 142
    ev = [snd(1, 'scream'), snd(7, 'grab'), snd(18, 'strain'), snd(27, 'scream2'), snd(SN + 1, 'crack'), dict(f=SN + 1, type='hurt', k=.6), dict(f=SN + 1, type='blood', at='fx_mouth', n=12, v=(0, 0, .3), spread=.5), snd(51, 'crunch'),
          dict(f=SN + 5, type='drip', at='fx_mouth', dur=2.4, rate=12), snd(112, 'growl')]
    yaw = Ch((7, 0), (14, 6), (20, 16), (26, 22), (30, 33), (SN - 1, 42), (SN + 3, -112, 'snap'), (50, -116), (53, -138, 'snap'), (LET, -138))
    tilt = Ch((7, (-8, 0)), (20, (-6, 3)), (SN - 1, (-10, -8)), (SN + 3, (4, 20), 'snap'), (50, (6, 22)), (53, (8, 31), 'snap'), (LET, (12, 30)))
    hy = Ch((7, 0), (20, 12), (SN - 1, 27), (SN + 3, -22, 'snap'), (50, -22), (53, -27, 'snap'), (LET, -27))     # the skull slips a little inside the hands
    GL = head_grip('L', (-1, -.12, -.02), (.1, 1, .16)); GRr = head_grip('R', (1, -.12, -.02), (-.1, 1, .16))
    cam.hit(7, .7, 5); cam.hit(SN + 1, 2.0, 6); cam.hit(51, 1.0, 5); cam.hit(112, .5, 16)
    for f in range(L + 1):
        F = Frame(); g = E(f, 7, 12); alive = 1 - E(f, SN, SN + 3); fight = g * alive; held = f <= LET
        lean = -8 * E(f, 0, 6); sag = .14 * E(f, SN + 2, 54)
        goals = stand(D, off=vec(noise(f, 3, 1.1) * .02 * fight, .03 * E(f, 0, 6), -sag), lean=lean + noise(f, 4, 1.6) * 5 * fight, twist=yaw(f) * .22 * alive + noise(f, 6, 1.5) * 5 * fight, hpitch=-8 * E(f, 1, 7), w=(.5 - .2 * fight) * (.12 + .88 * alive), wf=.6 * alive + .25, wh=.4)
        if fight > .05: goals.update(kicks(D, f, .45 * fight))
        goals.update(arms_goal(D, f, E(f, 0, 7, 'out') * alive, .32 * (1 - g)))
        pins = {}
        if held and g > 0:
            c = T4(vec(noise(f, 61, 2) * .008 * fight, D - .02, -sag * 1.05) + REST['H0'], rot(tilt(f).x if hasattr(tilt(f), 'x') else 0, tilt(f)[1], yaw(f) + noise(f, 62, 5) * 2 * fight)) @ T4(-REST['H0'], I3)
            Hp = mlerp(doll.parts()['head'], c, g if f < 13 else 1); pins = {k: Hp @ REST[k] for k in HEAD}
        if f > SN: doll.neck_loose = E(f, SN, SN + 4)
        if f > LET: goals = lie((.1, D + .22, .12), (.45, 1, 0), (-.3, 0, 1), .08 * E(f, LET + 4, LET + 20) * (1 - .7 * E(f, LET + 34, LET + 50)), knee=(.2, .06), wh=.03 * E(f, LET + 4, LET + 20) * (1 - .7 * E(f, LET + 34, LET + 50)))
        if f == LET + 1: doll.kick({'N': (.55, .75, 0), 'SL': (.5, .5, 0), 'SR': (.5, .9, 0), 'P': (.1, .1, 0), 'H1': (.5, .8, 0)})
        if f == 100: doll.kick({'WL': (.1, 0, .5), 'KL': (0, 0, .4)})
        amt = E(f, 8, 14) * (1 - E(f, SN + 1, SN + 6))
        if 'aR' in st and amt > 0:
            hg = grips(F, doll, amt, {'L': (st['aR'][1], st['aR'][2], .72), 'R': (st['aL'][1], st['aL'][2], .72)})
            for x in 'LR': goals['W' + x] = (hg[x][0], .55 * amt)
        doll.step(goals, pins, damp=.985 if 'thud' not in st else .985 - .06 * E(f, st['thud'] + 4, st['thud'] + 20)); P = doll.parts(); H = P['head']
        # the hands turn with the skull, but only as far as wrists go
        Hh = T4(H @ HC, rot(tilt(f)[0], tilt(f)[1] * .7, hy(f))) @ T4(-HC, I3); Hh = mlerp(H, Hh, g)
        if held: st['Hh'] = Hh.copy()
        op = lambda h, X: aim_hand(vec(X * .36, .5, 1.42), (X * .12, 1, .35), (X * .25, -.3, 1), curls(8, 12, 7))      # let go: both hands open outwards
        hl = phases(f, ready('L'), (0, 7, lambda f: GL.on(Hh if held else st['Hh']), 'io', (-.08, 0, .04)), (LET, LET + 7, lambda f: op(GL.on(st['Hh']), -1), 'out'), (LET + 7, LET + 28, hang('L')))
        hr = phases(f, ready('R'), (0, 7, lambda f: GRr.on(Hh if held else st['Hh']), 'io', (.08, 0, .04)), (LET, LET + 7, lambda f: op(GRr.on(st['Hh']), 1), 'out'), (LET + 7, LET + 28, hang('R')))
        monster_arm(F, 'L', hl, (-1.2, .05, 1.1)); monster_arm(F, 'R', hr, (1.2, .05, 1.1)); st['aL'], st['aR'] = F.arm['L'], F.arm['R']
        hands = grips(F, doll, amt, {'L': (F.arm['R'][1], F.arm['R'][2], .72), 'R': (F.arm['L'][1], F.arm['L'][2], .72)}) if amt > 0 else None
        survivor(F, doll, hands, {x: 18 + 52 * amt for x in 'LR'})
        body(F, vec(0, 0, 0)); [monster_leg(F, x, foot_home(x, vec(0, 0, 0)), I3, vec(0, 0, 0)) for x in 'LR']
        hc = H @ HC; look = lerp(hc + vec(0, 0, -.09), hc.lerp(doll.p['P'], .45), E(f, LET, LET + 16)); cam(F, f, look, shake=.14 * fight + .25 * E(f, 20, SN) * alive, lag=.28)
        thud(doll, st, ev, f)
        sc = scream(f, E(f, 1, 5) * alive) if alive > .02 else {'VMouth': (1.1, 1, 2.2)}
        if f > SN: sc['VMouthBlood'] = (1, 1, E(f, SN + 2, SN + 40, 'out'))
        fr.append(finish(F, sc))
    return fr, ev

def k_eyes():
    D = .72; doll = Doll(D); cam = Cam(); st = {}; fr = []; IN = 31; OUT = 80; L = 165
    GL = head_grip('L', (-1, .02, .12), (.12, 1, .3))
    EYE = {x: vec(X * .036, -.094, 1.697) for x, X in (('L', 1), ('R', -1))}; d = vec(-.42, .66, .5).normalized()
    ev = [snd(1, 'scream'), snd(7, 'grab'), snd(22, 'whimper'), snd(IN, 'squelch')] + [dict(f=IN, type='blood', at='fx_eye.' + x, n=26, v=(0, -.8, .4), spread=.8) for x in 'LR'] + [dict(f=IN, type='hurt', k=.7), snd(IN + 2, 'scream2')] + \
         [dict(f=IN + 2, type='spurt', at='fx_eye.' + x, dur=1.4, rate=20, v=(0, -1.0, .2)) for x in 'LR'] + [snd(48, 'squelch'), snd(64, 'squelch'), snd(OUT, 'rip')] + [dict(f=OUT, type='blood', at='fx_eye.' + x, n=30, v=(0, -1.5, .4), spread=.9) for x in 'LR'] + \
         [dict(f=OUT + 2, type='drip', at='fx_eye.' + x, dur=3, rate=9) for x in 'LR'] + [snd(92, 'whimper'), snd(140, 'growl')]
    depth = Ch((4, -.2), (12, -.13), (20, -.075), (26, -.05), (IN - 3, -.085), (IN, .03, 'in'), (44, .034), (50, .024), (56, .042), (66, .03), (OUT - 3, .044), (OUT + 3, -.15, 'out'), (95, -.17))
    ang = Ch((7, (-6, 0, 0)), (14, (-12, 0, -9)), (20, (-10, 3, 9)), (26, (-13, 0, -7)), (IN, (-15, 0, 0)), (IN + 3, (-24, 0, 0)), (46, (-14, 5, 7)), (56, (-18, -5, -8)), (68, (-13, 4, 6)), (OUT, (-12, 0, 0)), (OUT + 4, (-2, 0, 0)))
    def claw(H, f, wig):
        dd = depth(f); tip = (EYE['L'] + EYE['R']) / 2 + d * dd; h = aim_hand(tip - d * .315 + wig, d, (-.1, -.55, .8), curls(88, 99)); h.f[0] = (R(-15), -R(60), -R(78))
        for q, x in ((1, 'R'), (2, 'L')): point_finger('R', h, q, EYE[x] + d * dd + vec(0, 0, .01) * (dd < -.02))
        return h.on(H)
    cam.hit(7, .7, 5); cam.hit(IN, 1.6, 8); cam.hit(48, .4, 4); cam.hit(64, .4, 4); cam.hit(OUT, 1.2, 6); cam.hit(140, .5, 16)
    for f in range(L + 1):
        F = Frame(); g = E(f, 7, 12); held = f < OUT + 3; conv = E(f, IN, IN + 2) * (1 - E(f, OUT, OUT + 4)); fight = g * (1 - E(f, OUT, OUT + 3)); FALL = 106
        up = 1 - E(f, FALL, FALL + 9); stag = E(f, OUT + 2, FALL, 'out')
        goals = stand(D, off=vec(noise(f, 3, 1.1) * .02 * fight + .06 * math.sin((f - OUT) * .3) * stag, .03 * E(f, 0, 6) + .2 * stag, -.03 * conv - .05 * stag), lean=-7 * E(f, 0, 6) + 14 * stag * (1 - E(f, 98, FALL + 4) * 2.2) + noise(f, 4, 2.4) * (4 * fight + 4 * conv), twist=noise(f, 6, 2.2) * (6 * fight + 7 * conv), hpitch=-6 * E(f, 1, 7) + 16 * stag, hyaw=noise(f, 8, 2) * 12 * stag, w=.45 * up, wh=.4 * up, wf=.6 * up * (1 - .4 * conv))
        if fight > .05: goals.update(kicks(D, f, .35 * fight + .3 * conv))
        elif f < FALL + 6:   # stumbling steps back
            for x, X, ph in (('L', 1, 0), ('R', -1, 11)):
                t = max(0, min(1, (f - OUT - 2 - ph) / 11)); o = .2 * ease('io', t); goals['A' + x] = (vec(X * .13, D + .01 + o, .09 + .1 * math.sin(math.pi * t)), .5 * up); goals['T' + x] = (goals['A' + x][0] + vec(X * .02, -.14, -.06), .3 * up)
        goals.update(arms_goal(D, f, E(f, 0, 7, 'out'), .32 * (1 - g)) if f < 13 else {})
        pins = {}
        if held and g > 0:
            c = T4(vec(noise(f, 61, 3) * (.006 * fight + .006 * conv), D - .01, -.025 * conv) + REST['H0'], rot(*(ang(f) + vec(noise(f, 63, 5), 0, noise(f, 62, 5)) * 1.6 * conv))) @ T4(-REST['H0'], I3)
            Hp = mlerp(doll.parts()['head'], c, g if f < 13 else 1); pins = {k: Hp @ REST[k] for k in HEAD}
        if f > FALL: goals.update(lie((.05, D + .5, .11), (.18, 1, 0), (-.2, 0, 1), .12 * E(f, FALL + 3, FALL + 16) * (1 - .7 * E(f, FALL + 32, FALL + 46)), knee=(.05, .28)) if f > FALL + 5 else {})
        if f == FALL: doll.kick({'N': (.1, .8, 0), 'SL': (0, .7, 0), 'SR': (.1, .8, 0), 'H1': (.1, .9, 0)})
        if f in (138, 146): doll.kick({'WR': (-.2, 0, .8), 'KL': (0, 0, .9)})
        amt = E(f, 8, 14) * (1 - E(f, OUT, OUT + 5)); face = E(f, OUT + 6, OUT + 15) * (1 - E(f, FALL + 4, FALL + 16))
        spec = lambda a, b: {'L': (a[1], a[2], .74), 'R': (b[1], b[2], .68)}
        if 'aR' in st and amt > 0:
            hg = grips(F, doll, amt, spec(st['aR'], st['aL']))
            for x in 'LR': goals['W' + x] = (hg[x][0] + nz3(f, 70, 3) * .02 * conv, .55 * amt)
        def cover(P, x):   # palms pressed over the eyes, elbows out
            X = 1 if x == 'L' else -1; H = P['head']; m = H.to_3x3(); palm = H @ vec(X * .042, -.142, 1.672); dr = m @ vec(-X * .34, .1, 1); return palm - dr.normalized() * .05, dr, m @ vec(X * .1, -1, .1), face
        if face > 0:
            P0 = doll.parts()
            for x, X in (('L', 1), ('R', -1)): goals['W' + x] = (cover(P0, x)[0], .6 * face); goals['E' + x] = (P0['chest'] @ vec(X * .33, -.2, 1.2), .25 * face)
        doll.step(goals, pins, damp=.985 if 'thud' not in st else .985 - .06 * E(f, st['thud'] + 4, st['thud'] + 20)); P = doll.parts(); H = P['head']
        if held: st['H'] = H.copy()
        wig = vec(noise(f, 52, 3), 0, noise(f, 53, 3)) * .006 * conv
        hl = phases(f, ready('L'), (0, 7, lambda f: GL.on(st['H']), 'io', (-.08, 0, .04)), (OUT + 1, OUT + 7, lambda f: Hand(GL.on(st['H']).w + vec(-.13, -.08, .02), GL.on(st['H']).m, curls(4, 8, 6)), 'out'), (OUT + 9, OUT + 30, hang('L')))
        two = [(R(-15), -R(60), -R(78)), (R(4), -R(8), -R(16)), (-R(4), -R(8), -R(16)), (0, -R(88), -R(99))]
        show = aim_hand(vec(.25, .5, 1.52), (-.22, .5, 1), (.25, .9, -.3), two)     # you look at what is on your claws
        hr = phases(f, ready('R'), (3, 14, lambda f: claw(st['H'], f, wig), 'io', (.05, -.05, -.05)), (OUT + 3, OUT + 13, show), (108, 128, hang('R')))
        monster_arm(F, 'L', hl, (-1.2, .05, 1.1)); monster_arm(F, 'R', hr, (.7, .1, .2)); st['aL'], st['aR'] = F.arm['L'], F.arm['R']
        hands = grips(F, doll, amt, spec(F.arm['R'], F.arm['L'])) if amt > 0 else {x: cover(P, x) for x in 'LR'} if face > 0 else None
        survivor(F, doll, hands, {x: 18 + 52 * amt - 6 * face for x in 'LR'})
        body(F, vec(0, 0, 0)); [monster_leg(F, x, foot_home(x, vec(0, 0, 0)), I3, vec(0, 0, 0)) for x in 'LR']
        hc = H @ HC; look = lerp(hc + vec(0, 0, -.09), hc.lerp(doll.p['P'], .4), E(f, FALL, FALL + 14)); cam(F, f, look, shake=.14 * fight + .3 * conv)
        thud(doll, st, ev, f)
        if f == FALL + 18: ev.append(dict(f=f, type='pool', at='fx_head', r=.4, grow=2.5))
        sc = scream(f, E(f, 1, 5) * (.7 + .5 * conv) * (1 - .6 * E(f, OUT, FALL)) * (1 - E(f, FALL + 8, FALL + 16) * .7))
        for x in 'LR':
            if f >= IN: sc |= {'VEye.' + x: 1e-4, 'VPupil.' + x: 1e-4, 'VSocket.' + x: 1, 'VTear.' + x: (1, 1, E(f, IN, IN + 45, 'out'))}
            elif f > 3: sc |= {'VEye.' + x: (1.12, 1, 1.35), 'VPupil.' + x: .8}
        fr.append(finish(F, sc))
    return fr, ev

def k_stomp():
    D = .85; doll = Doll(D); cam = Cam(); st = {}; fr = []; HIT = 13; S1 = 84; S2 = 122; L = 172
    ev = [snd(1, 'growl'), snd(3, 'scream'), snd(HIT, 'punch'), dict(f=HIT, type='hurt', k=.35), dict(f=HIT, type='blood', at='fx_mouth', n=32, v=(.3, 1.2, .8), spread=.9), dict(f=HIT + 4, type='drip', at='fx_mouth', dur=2, rate=9), snd(58, 'whimper'),
          snd(S1, 'crunch'), dict(f=S1, type='hurt', k=.5), dict(f=S1, type='blood', at='fx_mouth', n=34, v=(0, 0, 1.8), spread=.8), snd(S1 + 6, 'scream2'), snd(S2, 'splat'), dict(f=S2, type='hurt', k=.8), dict(f=S2, type='blood', at='fx_head', n=80, v=(0, 0, 1.2), spread=2.2),
          dict(f=S2 + 1, type='pool', at='fx_head', r=.7, grow=2), snd(148, 'roar')]
    cam.hit(HIT, 1.5, 5); cam.hit(S1, 1.8, 6); cam.hit(S2, 2.3, 7); cam.hit(148, .8, 18)
    fist = curls(88, 99); fist[0] = (0, -R(84), -R(99)); plan = {}
    foot = {x: foot_home(x, vec(0, 0, 0)) for x in 'LR'}; root = vec(0, 0, 0)
    for f in range(L + 1):
        F = Frame(); goals, pins = {}, {}
        if f < HIT:
            goals = stand(D, off=(0, .05 * E(f, 0, 7), 0), lean=-8 * E(f, 0, 7), hpitch=-6 * E(f, 1, 8), hyaw=-8 * E(f, 2, 8), w=.5); goals.update(arms_goal(D, f, E(f, 1, 9), .3, spread=.24))
        else:
            k = 1 - E(f, HIT, HIT + 4); goals = fade(stand(D, off=(0, .05, 0), lean=-8, w=.4, wh=.05, wf=.5), k)
            if f > HIT + 7: goals = lie((0, D + .5, .11), (.05, 1, 0), (0, 0, 1), .13 * E(f, HIT + 7, HIT + 20) * (1 - E(f, 46, 54)), knee=(.12, .03))
            if f == HIT: doll.kick({'H1': (.9, 3.4, .5), 'HF': (1.6, 3.6, .8), 'H0': (.6, 2.8, .4), 'N': (.25, 1.9, .5), 'SL': (.1, 1.5, .4), 'SR': (.4, 2.2, .4), 'NF': (.2, 1.8, .4), 'P': (0, .5, .2), 'WL': (.8, -.3, 1.6), 'WR': (-.8, -.3, 1.6)})
        if f == 44:   # they are down: plan the walk to them
            plan = dict(P=doll.p['P'].copy(), N=doll.p['N'].copy()); u = (plan['N'] - plan['P']); u.z = 0; plan['u'] = u.normalized(); plan['side'] = plan['u'].cross(vec(0, 0, 1))
            plan['r1'] = plan['P'] + plan['u'] * -.12 + vec(.1, 0, 0); plan['r1'].z = 0; plan['r2'] = plan['r1'] + plan['u'] * .42
        beg = E(f, 48, 60) * (1 - E(f, S1 - 1, S1 + 1)); hurt_ = E(f, S1 + 4, S1 + 14) * (1 - E(f, S2 - 1, S2))
        if plan and beg > 0:     # they push up on one elbow and hold a hand out
            u, p0 = plan['u'], plan['P']; s_ = plan['side']; n = p0 + u * .42 + vec(0, 0, .3) + nz3(f, 80, 1.5) * .02
            goals = lie(vec(p0.x, p0.y, .11), u, (0, 0, 1), .2 * beg, legs=.8, knee=(.3, .04)); goals |= {'N': (n, .16 * beg), 'H0': (n + u * .04 + vec(0, 0, .1), .16 * beg), 'H1': (n + u * .08 + vec(0, 0, .31), .16 * beg), 'HF': (n - u * .05 + vec(0, 0, .2), .16 * beg), 'WL': (n - u * .32 + s_ * .12 + vec(0, 0, .32) + nz3(f, 82, 2.4) * .04, .2 * beg),
                     'WR': (p0 + u * .25 - s_ * .34 + vec(0, 0, .035), .3 * beg)}
            sh_ = {k: n + REST[k].x * s_ + vec(0, 0, -.04) for k in ('SL', 'SR')}; goals |= {k: (v, .16 * beg) for k, v in sh_.items()}; goals['NF'] = (n + vec(0, 0, .06) - u * .14, .16 * beg)
        if plan and f > S1 - 2: goals.update(lie(plan['P'] * 1.0 + vec(0, 0, .11 - plan['P'].z), plan['u'], (0, 0, 1), .16 * (1 - .7 * E(f, S2 + 20, S2 + 34)), knee=(.07, .04)))
        # ---- your body: root, feet
        wk = lambda a, b: (E(f, a, b), bell(f, a, b))
        if plan:
            r1, r2 = plan['r1'], plan['r2']; a, ba = wk(46, 58); b, bb = wk(57, 69); c, bc = wk(100, 112)
            root = r1 * (.5 * a + .5 * b) + (r2 - r1) * c + vec(0, 0, -.03 * (ba + bb + bc)); home = lambda x, r: foot_home(x, Vector((r.x, r.y, 0)))
            foot['L'] = foot_home('L', vec(0, 0, 0)).lerp(home('L', r1), a).lerp(home('L', r2), c) + vec(-.04 * a, 0, .2 * ba + .14 * bc); foot['R'] = foot_home('R', vec(0, 0, 0)).lerp(home('R', r1), b) + vec(.04 * b, 0, .2 * bb)
        footm = {'L': rot(-22 * (bell(f, 46, 58) + bell(f, 100, 112))), 'R': rot(-22 * bell(f, 57, 69))}
        if plan and f > 70:
            if f <= S1 - 5: st['c'] = plan['P'] + plan['u'] * .36
            chest = Vector((st['c'].x, st['c'].y, .325)); 
            if f <= S2 - 6: hh = (doll.p['H0'] + doll.p['H1']) / 2; st['h'] = Vector((hh.x, hh.y, .13))
            back = plan['u'] * -.1; hi1 = root + plan['u'] * .3 + vec(.16, 0, .78); hi2 = root + plan['u'] * .36 + vec(.16, 0, .84)
            path = [(70, foot['R'], 0), (79, hi1, 'io'), (S1 - 3, hi1 + vec(0, 0, .03), 'io'), (S1, chest + back, 'in'), (S1 + 14, chest + back + vec(0, 0, -.02), 'lin'), (S1 + 28, hi2, 'io'), (S2 - 3, hi2 + vec(0, 0, .04), 'io'), (S2, st['h'] + back, 'in'), (S2 + 14, st['h'] + back + vec(0, 0, -.015), 'lin'), (S2 + 28, foot_home('R', Vector((root.x + .05, root.y, 0))), 'io')]
            pit = [(70, 0), (79, 28), (S1 - 3, 30), (S1, 0), (S1 + 14, 0), (S1 + 20, -15), (S1 + 28, 28), (S2 - 3, 30), (S2, 0), (S2 + 14, 0), (S2 + 28, 0)]
            for (fa, A, _), (fb, B, e) in zip(path, path[1:]):
                if fa <= f <= fb: foot['R'] = A.lerp(B, ease(e, (f - fa) / (fb - fa))); break
            else: foot['R'] = path[-1][1]
            footm['R'] = rot(Ch(*[(a, b) for a, b in pit])(f), 0, (14 * math.sin((f - S1) * .5) * bell(f, S1 + 2, S1 + 14)) + 20 * math.sin((f - S2) * .45) * bell(f, S2 + 2, S2 + 14))
        # ---- the stamps land
        pressed = S1 <= f <= S1 + 14
        if f == S1: doll.kick({'N': (0, 0, -3), 'NF': (0, 0, -3), 'P': (0, 0, -1), 'H1': (0, 0, 1.6), 'HF': (0, 0, 1.6), 'AL': (0, 0, 2.4), 'AR': (0, 0, 2.2), 'KL': (0, 0, 1.6), 'KR': (0, 0, 1.6), 'WL': (.2, 0, 2.6), 'WR': (-.2, 0, 2.6)})
        if pressed: goals['NF'] = (vec(doll.p['NF'].x, doll.p['NF'].y, .215), .6); goals['N'] = (vec(doll.p['N'].x, doll.p['N'].y, .125), .5)
        if f == S2: doll.kick({'AL': (0, 0, 1.9), 'AR': (0, 0, 2.1), 'KL': (0, 0, 1.4), 'KR': (0, 0, 1.4), 'WL': (.3, 0, 2.2), 'WR': (-.3, 0, 2.2)})
        if f in (134, 141, 153): doll.kick({'WL': (.2, 0, .8 if f < 150 else .4), 'KR': (0, 0, .9 if f < 150 else .5)})
        if f == S2: hh = (doll.p['H0'] + doll.p['H1']) / 2; st['h'] = Vector((hh.x, hh.y, .13))
        if f >= S2: pins = {k: st.setdefault('pin' + k, doll.p[k].copy()) for k in HEAD}
        # their hands go to the leg that is on them
        lg = E(f, S1 + 4, S1 + 11) * (1 - E(f, S1 + 15, S1 + 20)); hands = None
        if lg > 0:
            H_, K_, A_ = st['leg']; hg = grips(F, doll, lg, {'L': (A_, K_, .2), 'R': (A_, K_, .34)})
            for x in 'LR': goals['W' + x] = (hg[x][0], .4 * lg)
        doll.step(goals, pins, damp=.985 if 'thud' not in st else .985 - .06 * E(f, st['thud'] + 4, st['thud'] + 20)); P = doll.parts(); H = P['head']; hc = H @ HC
        body(F, root); [monster_leg(F, x, foot[x], footm[x], root) for x in 'LR']; st['leg'] = F.arm['legR']
        if lg > 0: H_, K_, A_ = st['leg']; hands = grips(F, doll, lg, {'L': (A_, K_, .2), 'R': (A_, K_, .34)})
        # ---- arms: a real wind-up, the punch goes through, then they hang
        if f <= HIT: st['face'] = H @ vec(.02, -.1, 1.655)
        fc = st['face']; dr = vec(-.16, 1, .08).normalized(); hitp = aim_hand(fc - dr * .135, dr, (.75, .1, .65), fist)
        wind = aim_hand(vec(.44, .02, 1.42), (-.2, 1, .12), (.9, .1, .4), fist); thru = aim_hand(fc - dr * .135 + vec(-.15, .1, -.09), vec(-.42, 1, .02), (.5, .2, .85), fist)
        hr = phases(f, ready('R'), (0, 9, wind), (9, HIT, hitp, 'in'), (HIT, HIT + 4, thru, 'out'), (HIT + 5, HIT + 20, lambda f: hang('R', root)))
        guard = aim_hand(vec(-.3, .36, 1.42), (.3, .7, .75), (-.6, -.6, .4), curls(38, 48)); hl = phases(f, ready('L'), (0, 9, guard), (HIT + 2, HIT + 24, lambda f: hang('L', root)))
        monster_arm(F, 'R', hr, (1.0, -.3, 1.0), root); monster_arm(F, 'L', hl, (-1.1, -.1, .8), root)
        cr = E(f, S2 - .5, S2 + 1, 'lin'); survivor(F, doll, hands, {x: 18 + 48 * lg + 20 * E(f, 1, 8) * (f < HIT) - 14 * beg for x in 'LR'}, crush=cr)
        if cr > 0: F.ob['Crush'] = (Vector((st['h'].x, st['h'].y, .004)), Quaternion((0, 0, 1), .4), vec(1, 1, 1) * (cr * (1.0 + .2 * E(f, S2, S2 + 14))))
        # ---- eyes
        tgt = hc + vec(0, 0, -.08) if f < HIT else hc.lerp(doll.p['P'], .35)
        if plan: tgt = tgt.lerp(hc.lerp(doll.p['N'], .6 - .4 * E(f, 100, 114)), E(f, 50, 66))
        if f >= S2 - 4: tgt = Vector((st['h'].x, st['h'].y, .1)) + vec(0, .06, 0)
        cam(F, f, tgt, pos=root + vec(.05 * E(f, 0, 8) - .07 * E(f, 9, HIT), .06 * E(f, 9, HIT) * (1 - E(f, HIT + 4, 26)) - .04 * E(f, 0, 8) * (1 - E(f, 9, HIT)), 0), roll=2.5 * bell(f, 46, 58) - 2.5 * bell(f, 57, 69), lag=.24, shake=.3 * E(f, 148, 150) * (1 - E(f, 158, 168)))
        thud(doll, st, ev, f)
        sc = scream(f, E(f, 2, 6) * (.4 if HIT + 20 < f < S1 else 1)) if f < S2 else {}
        if f > HIT: sc['VMouthBlood'] = (1, 1, E(f, HIT, HIT + 25, 'out')) if f < S2 else 1e-4
        if f >= S2: sc['VNeckStump'] = 1
        fr.append(finish(F, sc))
        if f in (52, 63, 107): ev.append(dict(f=f + 5, type='step'))
    return fr, ev
exec(compile(open(DIR + 'anim2.py').read(), 'anim2.py', 'exec'))
exec(compile(open(DIR + 'anim3.py').read(), 'anim3.py', 'exec'))
KILLS = {'spine': k_spine, 'twist': k_twist, 'eyes': k_eyes, 'stomp': k_stomp, 'jaw': k_jaw, 'heart': k_heart, 'half': k_half, 'feast': k_feast, 'choke': k_choke}

def pack(o):
    if isinstance(o, Matrix): return ('$M', [tuple(r) for r in o])
    if isinstance(o, Vector): return ('$V', tuple(o))
    if isinstance(o, Quaternion): return ('$Q', tuple(o))
    if isinstance(o, dict): return {k: pack(v) for k, v in o.items()}
    if isinstance(o, tuple): return ('$T', [pack(v) for v in o])
    if isinstance(o, list): return [pack(v) for v in o]
    return o
def unpack(o):
    if isinstance(o, tuple): return {'$M': Matrix, '$V': Vector, '$Q': Quaternion, '$T': lambda l: tuple(unpack(v) for v in l)}[o[0]](o[1])
    if isinstance(o, dict): return {k: unpack(v) for k, v in o.items()}
    if isinstance(o, list): return [unpack(v) for v in o]
    return o
def bake():
    info = {}; f0 = 0; ANIM = [OB['KillCam']] + [OB[n] for n in FREE + SCALED]
    for o in ANIM: o.rotation_mode = 'QUATERNION'
    OB['MonsterRoot'].location = (0, 0, 0); last = {}; keys = {}
    def put(tgt, path, F, val):
        if path == 'rotation_quaternion':
            q = last.get((tgt, path)); val = Quaternion(val)
            if q and q.dot(val) < 0: val = -val
            last[(tgt, path)] = val
        keys.setdefault((tgt, path), []).append((F, tuple(val)))
    for name in [k for k in KILLS if os.path.exists(DIR + f'rec_{k}.pkl')]:
        fr, ev = pickle.load(open(DIR + f'rec_{name}.pkl', 'rb')); fr = unpack(fr); info[name] = dict(start=f0, end=f0 + len(fr) - 1, events=sorted(ev, key=lambda e: e['f']))
        for i, rec in enumerate(fr):
            v, m, ob = rec[:3]; g = rec[3] if len(rec) > 3 else {}; defaults(ob, g)
            for arm, vis, bones, rest in (('V', v, Vb, VR_), ('M', m, Mb, MR_), ('G', g, Gb, GR_)):
                for b in bones:
                    M = vis[b.name]; B = (vis[b.parent.name] @ rest[b.parent.name].inverted() @ rest[b.name]).inverted() @ M if b.parent else rest[b.name].inverted() @ M
                    l, r, s = B.decompose(); put((arm, b.name), 'location', f0 + i, l); put((arm, b.name), 'rotation_quaternion', f0 + i, r); put((arm, b.name), 'scale', f0 + i, s)
            for n, val in ob.items():
                if isinstance(val, tuple): put(('O', n), 'location', f0 + i, val[0]); put(('O', n), 'rotation_quaternion', f0 + i, val[1]); put(('O', n), 'scale', f0 + i, val[2])
                else: put(('O', n), 'scale', f0 + i, val)
        f0 += len(fr) + 9
    for pb in list(V.pose.bones) + list(MA.pose.bones) + list(GA.pose.bones): pb.rotation_mode = 'QUATERNION'
    acts = {}
    for ((kind, n), path), ks in keys.items():
        ob = V if kind == 'V' else MA if kind == 'M' else GA if kind == 'G' else OB[n]; dp = path if kind == 'O' else f'pose.bones["{n}"].{path}'
        (ob if kind == 'O' else ob.pose.bones[n]).keyframe_insert(path, frame=0)
        act = ob.animation_data.action; bag = act.layers[0].strips[0].channelbag(ob.animation_data.action_slot)
        for i in range(len(ks[0][1])):
            fc = bag.fcurves.find(dp, index=i); fc.keyframe_points.clear(); fc.keyframe_points.add(len(ks)); fc.keyframe_points.foreach_set('co', [x for F, v in ks for x in (F, v[i])]); fc.keyframe_points.foreach_set('interpolation', [1] * len(ks)); fc.update()
    s = bpy.context.scene; s.frame_start, s.frame_end = 0, f0 - 9; json.dump(info, open(DIR + 'kills.json', 'w')); bpy.ops.wm.save_as_mainfile(filepath=DIR + 'kills.blend'); print('baked', {k: v['end'] - v['start'] for k, v in info.items()})
if __name__ == '__main__':
    if sys.argv[1] == 'rec':
        fr, ev = KILLS[sys.argv[2]](); pickle.dump((pack([(F.v, F.m, F.ob, F.g) for F in fr]), ev), open(DIR + f'rec_{sys.argv[2]}.pkl', 'wb')); print('recorded', sys.argv[2], len(fr), 'FOLDED TOO FAR ' + str(BENT) if BENT else '')
    else: bake()
