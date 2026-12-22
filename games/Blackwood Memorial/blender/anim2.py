# The second set of kills: jaw, heart, half, feast. Runs inside anim.py (same helpers).
HINGE = OB['JRJaw'].matrix_world.to_translation()
def feet(F, root=vec(0, 0, 0)): body(F, root); [monster_leg(F, x, foot_home(x, root), I3, root) for x in 'LR']
def settle(st, f): return .985 if 'thud' not in st else .985 - .06 * E(f, st['thud'] + 4, st['thud'] + 20)
def head_pose(D, off, r): return T4(vec(0, D, 0) + REST['H0'] + off, rot(*r)) @ T4(-REST['H0'], I3)
def screen(f, k, n=14): return dict(f=f, type='screen', k=k, n=n)
def bld(f, at, n, v, spread): return dict(f=f, type='blood', at=at, n=n, v=v, spread=spread)
def flow(f, at, dur, rate, v=None): return dict(f=f, type='spurt', at=at, dur=dur, rate=rate, v=v) if v else dict(f=f, type='drip', at=at, dur=dur, rate=rate)
def ballistic(p, v, f, z=.03):
    t = f / 30; q = p + v * t + vec(0, 0, -4.9 * t * t)
    if q.z < z:
        tl = (v.z + math.sqrt(v.z ** 2 + 19.6 * max(0, p.z - z))) / 9.8; q = p + v * tl; q.z = z; q += vec(v.x, v.y, 0) * .12 * (1 - math.exp(-(t - tl) * 6)); return q, tl
    return q, t

def neck_hold(th, z, dz, thumb=60): return body_grip('L', (0, -.004, z), (-math.sin(R(th)), -math.cos(R(th)), 0), (-math.cos(R(th)), math.sin(R(th)), dz), gap=.021, thumb=thumb, dist=neck_dist)
NECK = neck_hold(58, 1.512, .20)
def choke(C, H):
    """the hand rides on the neck, the thumb presses up into the jaw wherever the head goes"""
    h = NECK.on(C); point_finger('L', h, 0, H @ vec(-.096, .0, 1.660)); return h

JV = (.062, .062, .053, 8, .221, .18, -.035, 1.314, .478)      # how they drop: found by trying many and keeping the smoothest
def k_jaw():
    D = .72; doll = Doll(D); cam = Cam(); st = {}; fr = []; HK = 13; CR = 44; RIP = 66; TOSS = 116; LET = 128; L = 192
    ev = [snd(1, 'scream'), snd(8, 'grab'), snd(20, 'strain'), snd(30, 'scream2'), snd(CR, 'crack'), dict(f=CR, type='hurt', k=.4), bld(CR, 'fx_throat', 16, (0, -.8, .3), .7), flow(CR + 2, 'fx_throat', .8, 16), snd(54, 'squelch'), snd(56, 'whimper'),
          snd(RIP, 'rip'), snd(RIP + 1, 'crunch'), bld(RIP, 'fx_throat', 60, (0, -1.4, .6), 1.4), dict(f=RIP, type='hurt', k=.75), screen(RIP + 1, .5, 7), flow(RIP + 1, 'fx_throat', 1.3, 46, (0, -.9, .1)), flow(RIP + 8, 'fx_throat', 3.2, 26), flow(RIP + 3, 'fx_JRJaw', 1.6, 12), snd(88, 'squelch'), snd(100, 'growl')]
    ang = Ch((8, (-6, 0, 0)), (16, (-10, 0, -4)), (24, (-14, 3, 5)), (34, (-16, -3, -5)), (CR - 1, (-19, 0, 2)), (CR + 2, (-24, 0, 0)), (56, (-24, 3, 4)), (RIP - 1, (-29, 0, 0)), (RIP + 3, (-38, 3, 5), 'out'), (82, (-20, -3, -3)), (104, (-15, 4, 3)), (LET, (-13, -3, 0)))
    pos = Ch((8, (0, -.02, 0)), (20, (.01, -.03, .02)), (32, (-.01, -.03, .04)), (CR, (0, -.03, .05)), (RIP - 1, (0, -.03, .07)), (RIP + 3, (-.02, .03, .08), 'out'), (84, (-.05, .03, .02)), (LET, (-.07, .04, -.01)))
    opn = Ch((0, 2), (6, 17), (HK, 20), (22, 24), (28, 22), (36, 31), (CR - 1, 35), (CR + 2, 52, 'snap'), (52, 50), (RIP - 1, 66))
    TU = [vec(-.044, -.074, 1.612), vec(-.020, -.082, 1.611), vec(.004, -.083, 1.611)]; TL_ = [vec(-.014, -.066, 1.606), vec(.012, -.066, 1.606), vec(.037, -.058, 1.606)]; mid = TL_[1]
    dU, nU = vec(.40, .42, -.81), vec(-.2, -1, -.2); hU = aim_hand(vec(-.062, -.180, 1.752) - dU.normalized() * .11, dU, nU, curls(0)); [point_finger('L', hU, q + 1, TU[q]) for q in range(3)]; point_finger('L', hU, 0, vec(-.096, -.030, 1.672))
    dL, nL = vec(-.15, .80, .58), vec(.1, -.6, .8); hL = aim_hand(vec(.028, -.228, 1.578) - dL.normalized() * .11, dL, nL, curls(0))
    def jaw_hand(H, J, op):
        """the hand gives a little as the jaw swings down, but its claws stay hooked behind the teeth"""
        JR = J @ T4(-HINGE, I3); HH = H @ T4(mid, rot(op * .38)) @ T4(-mid, I3); HH = T4(JR @ mid - HH @ mid, I3) @ HH; h = hL.on(HH)
        for q in range(3): point_finger('R', h, q + 1, JR @ TL_[q])
        point_finger('R', h, 0, JR @ vec(-.030, -.084, 1.570)); return h
    cam.hit(8, .7, 5); cam.hit(CR, 1.2, 5); cam.hit(RIP, 2.0, 7)
    show = T4(vec(.095, .53, 1.69), rot(26, 4, -24))
    for f in range(L + 1):
        F = Frame(); g = E(f, 7, HK); off = f >= RIP; held = f <= LET; alive = 1 - E(f, RIP + 34, LET); fight = g * (1 - E(f, RIP, RIP + 6)); weak = E(f, RIP + 4, RIP + 14) * alive
        goals = stand(D, off=vec(noise(f, 3, 1.1) * .03 * (fight + .4 * weak), .03 * E(f, 0, 6), -.05 * E(f, RIP + 6, LET)), lean=-8 * E(f, 0, 6) + noise(f, 4, 1.6) * 5 * (fight + .5 * weak), twist=noise(f, 6, 1.5) * 8 * (fight + .5 * weak), hpitch=-8 * E(f, 1, 7), w=(.5 - .24 * g) * (.35 + .65 * alive), wf=.6 * (.4 + .6 * alive), wh=.4)
        if fight > .05: goals.update(kicks(D, f, .55 * fight))
        goals.update(arms_goal(D, f, E(f, 0, 7, 'out'), .32 * (1 - g)))
        pins = {}
        if held and g > 0:
            Hm = head_pose(D, pos(f) + nz3(f, 60, 3) * .006 * (fight + .5 * weak), ang(f)); Hp = mlerp(doll.parts()['head'], Hm, g if f <= HK else 1); pins = {k: Hp @ REST[k] for k in HEAD}
        if f > LET: goals = lie((-.10, D + .34, .12), (JV[0], 1, 0), (JV[1], 0, 1), JV[2] * E(f, LET + JV[3], LET + JV[3] + 16) * (1 - .7 * E(f, LET + 34, LET + 48)), legs=JV[4], knee=(JV[5], .05), wh=.03 * E(f, LET + 4, LET + 20))
        if f == LET + 1: doll.kick({'N': (JV[6], JV[7], 0), 'SL': (JV[6], JV[7] + .1, 0), 'SR': (JV[6], JV[7] - .15, 0), 'H1': (JV[6], JV[7], 0), 'P': (JV[6] * .3, JV[8], 0), 'HL': (0, JV[8], 0), 'HR': (0, JV[8], 0)})
        if f in (160, 169): doll.kick({'WR': (.2, 0, .7), 'KL': (0, 0, .5)})
        amt = E(f, 9, 15) * (1 - E(f, RIP + 1, RIP + 8)); spec = lambda aR, aL: {'L': (aR[1], aR[2], .60), 'R': (aL[1], aL[2], .62)}
        if 'aR' in st and amt > 0:
            hg = grips(F, doll, amt, spec(st['aR'], st['aL']))
            for x in 'LR': goals['W' + x] = (hg[x][0], .55 * amt)
        if weak > 0:       # their hands go to where their mouth was
            C = doll.parts()['chest']
            for x, X in (('L', 1), ('R', -1)): goals['W' + x] = (C @ (vec(X * .10, -.27, 1.47 - .05 * X) + nz3(f, 70 + X, 2.6) * .035), .34 * weak); goals['E' + x] = (C @ vec(X * .33, -.16, 1.17), .15 * weak)
        doll.step(goals, pins, damp=settle(st, f)); P = doll.parts(); H = P['head']
        if held: st['H'] = H.copy()
        op = opn(f) + noise(f, 72, 5) * 1.6 * fight * (f > HK); sc = scream(f, 0); jm = None
        stretch = 1 + .10 * E(f, CR + 4, RIP - 1, 'in')
        if not off: st['J'] = H @ T4(HINGE, rot(op)); J = st['J']; st['op'] = op
        else:
            yank = T4(vec(.12, .45, 1.42), rot(40, 10, 40)); J0 = st['J']; J = mlerp(J0, yank, E(f, RIP - 1, RIP + 5, 'out')); s2 = T4(show.translation + vec(.0, 0, .02) * noise(f, 74, .8), show.to_3x3() @ rot(0, 0, 24 * math.sin((f - 86) * .13) * E(f, 86, 94)))
            J = mlerp(J, s2, E(f, RIP + 7, RIP + 21)); wind = T4(vec(.02, .42, 1.50), show.to_3x3() @ rot(0, 0, 14)); fl = T4(vec(.40, .62, 1.62), show.to_3x3() @ rot(0, 0, -50)); J = mlerp(J, wind, E(f, TOSS - 10, TOSS - 3)); J = mlerp(J, fl, E(f, TOSS - 3, TOSS + 3, 'lin')); st['Jh'] = J
            if f > TOSS:
                if 'jp' not in st: st['jp'] = J.copy()
                p, t = ballistic(st['jp'].translation, vec(1.15, 1.5, .9), f - TOSS); land = Matrix(((-1, 0, 0), (0, 1, 0), (0, 0, -1))) if False else rot(0, 0, 80); q = st['jp'].to_3x3() @ rot(520 * t, 260 * t, 0); J = T4(p, slerp3(q, land, 1 if p.z <= .0301 else 0) if p.z <= .0301 else q)
                if p.z <= .0301: J = T4(vec(p.x, p.y, .066), rot(0, 0, 80)); 
                if p.z <= .0301 and 'jl' not in st: st['jl'] = f; ev.append(snd(f, 'squelch')); ev.append(bld(f, 'fx_JRJaw', 14, (.2, .2, .7), .7))
            jm = J
        new_face(F, sc, H, op, jm, stretch if not off else 1, tongue=0 if not off else 1, droop=44 * E(f, RIP, RIP + 10) + 5 * noise(f, 73, 2) * alive, f=f)
        if off: sc |= {'VTatter': 1, 'VBib': (.8 + .2 * E(f, RIP, RIP + 30), 1, max(.02, E(f, RIP, RIP + 30, 'out')))}; sc |= {'VBibLow': (1, 1, E(f, RIP + 14, RIP + 60, 'out'))} if f > RIP + 14 else {}
        sc |= {'VBrow.L': (1, 1, 1.5), 'VBrow.R': (1, 1, 1.5)} if f > 3 else {}
        if f > 5: k = 1 - .8 * E(f, LET - 6, LET + 20); sc |= {'VEye.' + x: (1 + .12 * k, 1, 1 + .38 * k) for x in 'LR'}; sc |= {'VPupil.' + x: 1 - .25 * k for x in 'LR'}
        # cheeks: strands that stretch between skull and jaw, then snap
        if not off and f > CR:
            JR = J @ T4(-HINGE, I3)
            for k in range(8):
                X = 1 if k % 2 else -1; y = -.058 + (k // 2) * .021; a = vec(X * .079 * math.sqrt(1 - (y / .12) ** 2), y, 1.627); b = vec(a.x * .93, y - .004, 1.614); br = CR + 8 + k * 2.2 + (k // 2) * 1.4
                if f < br: strand(F, k, H @ a, JR @ b, .0065 * (1 - .6 * E(f, CR, br)))
        elif off and f < RIP + 4: JR = J @ T4(-HINGE, I3); [strand(F, k, H @ vec((-1) ** k * .07, -.01, 1.62), JR @ vec((-1) ** k * .066, -.005, 1.617), .004 * (1 - E(f, RIP, RIP + 4))) for k in range(4)]
        # ---- hands
        op_ = st['op']; hook = lambda f: hU.on(st['H'])
        away = lambda f: Hand(hU.on(st['H']).w + vec(-.12, -.10, .06), hU.on(st['H']).m, curls(6, 14, 6))
        hl = phases(f, ready('L'), (0, HK - 2, hook, 'io', (-.05, -.10, .10)), (LET, LET + 7, away, 'out'), (LET + 8, LET + 30, hang('L')))
        grab = lambda f: jaw_hand(st['H'], st['J'], op_) if f < RIP else st['Jh0'].on(st['Jh'] @ st['Jr'].inverted())
        if f < RIP: st['Jh0'] = jaw_hand(st['H'], st['J'], op_); st['Jr'] = st['J'].copy()
        opened = lambda f: Hand(grab(f).w, grab(f).m, curls(-4, 8, 7)); hr = phases(f, ready('R'), (0, HK - 1, grab, 'io', (.04, -.10, -.12)), (TOSS - 1, TOSS + 3, opened, 'out'), (TOSS + 6, TOSS + 30, hang('R')))
        monster_arm(F, 'L', hl, (-1.0, .05, 2.35 - 1.1 * E(f, LET, LET + 18))); monster_arm(F, 'R', hr, (.75, .05, .75)); st['aL'], st['aR'] = F.arm['L'], F.arm['R']
        hands = grips(F, doll, amt, spec(F.arm['R'], F.arm['L'])) if amt > 0 else None
        survivor(F, doll, hands, {x: 18 + 52 * amt for x in 'LR'}); feet(F)
        hc = H @ HC; look = hc + vec(0, 0, -.07); seen = E(f, RIP + 10, RIP + 22) * (1 - E(f, TOSS - 2, TOSS + 8)); look = look.lerp((J.translation + vec(0, .05, .03)).lerp(hc, .22), seen)
        fly = bell(f, TOSS - 1, TOSS + 20); look = look + vec(.22, 0, -.12) * fly; look = look.lerp(hc.lerp(doll.p['P'], .45), E(f, LET, LET + 16)); cam(F, f, look, pos=vec(0, .02 * E(f, CR, RIP) - .05 * E(f, RIP, RIP + 8), 0), shake=.16 * fight + .28 * E(f, 34, RIP - 1) * (f < RIP), lag=.26)
        thud(doll, st, ev, f)
        if f == LET + 26: ev.append(dict(f=f, type='pool', at='fx_throat', r=.5, grow=2.3))
        fr.append(finish(F, sc))
    return fr, ev

def k_heart():
    D = .76; doll = Doll(D); cam = Cam(); st = {}; fr = []; UP = 24; HIT = 42; OUT = 62; CRU = 116; LET = 136; L = 196; HZ_ = vec(.035, -.1, 1.315)
    beat = [70, 82, 95, 109]
    ev = [snd(1, 'scream'), snd(7, 'grab'), snd(18, 'strain'), snd(28, 'whimper'), snd(HIT, 'punch'), snd(HIT + 1, 'crunch'), bld(HIT, 'fx_hole', 46, (0, -1.4, .5), 1.2), dict(f=HIT, type='hurt', k=.6), snd(HIT + 4, 'scream2'), snd(52, 'squelch'), flow(HIT + 2, 'fx_hole', .7, 20),
          snd(OUT, 'rip'), bld(OUT, 'fx_hole', 50, (0, -1.6, .3), 1.0), flow(OUT + 1, 'fx_hole', 1.4, 34, (0, -1.0, .2)), flow(OUT + 16, 'fx_hole', 2.4, 16), flow(OUT + 4, 'fx_Heart', 1.6, 10)] + [snd(b, 'heartbeat') for b in beat] + \
         [flow(b, 'fx_Heart', .12, 60, (.1, -.2, 1.1)) for b in beat[:3]] + [snd(100, 'whimper'), snd(CRU, 'splat'), bld(CRU, 'fx_Heart', 70, (0, -1.0, .8), 1.8), dict(f=CRU, type='hurt', k=.7), screen(CRU, 1, 18), flow(CRU + 1, 'fx_Heart', 1.0, 40), snd(164, 'growl')]
    
    HD, HN = vec(-.24, 1, .02), vec(1, .2, .35); fist = curls(88, 99); fist[0] = (0, -R(80), -R(95))
    # how the heart sits in the hand: upright in the palm, claws round it
    hs = .88; cen = vec(0, .092, -.080); hq = rot(8, 180, 0) @ rot(0, 0, 0)
    def hd(q): u = q - cen; k = vec(u.x / .043, u.y / .042, u.z / .062).length; return u.length * (1 - 1 / max(k, 1e-6))
    hold_f = wrap('R', Hand(vec(0, 0, 0), I3, curls(0)), hd, thumb=48, spread=6).f
    def hc(q): u = q - vec(0, .088, -.052); k = vec(u.x / .034, u.y / .030, u.z / .030).length; return u.length * (1 - 1 / max(k, 1e-6))
    crush_f = wrap('R', Hand(vec(0, 0, 0), I3, curls(0)), hc).f; crush_f[0] = (hold_f[0][0], hold_f[0][1] - R(14), hold_f[0][2] - R(24))
    lift = Ch((7, 0), (12, .02), (UP, .29), (34, .27), (HIT - 1, .28), (HIT + 2, .30, 'out'), (54, .27), (OUT - 1, .28), (OUT + 3, .25, 'out'), (90, .26), (CRU, .25), (LET, .23))
    cam.hit(7, .7, 5); cam.hit(HIT, 2.0, 6); cam.hit(OUT, 1.4, 6); cam.hit(CRU, 1.3, 6)
    def beat_s(f):
        s = 1 + .035 * noise(f, 90, 5)
        for b in beat: s += .17 * bell(f, b - 1, b + 4) + .10 * bell(f, b + 4, b + 9) if f >= b - 1 else 0
        return s
    for f in range(L + 1):
        F = Frame(); g = E(f, 6, 11); held = f <= LET; alive = 1 - E(f, CRU, CRU + 12); fight = g * (1 - E(f, HIT, HIT + 3)); weak = E(f, HIT + 3, HIT + 10) * alive; z = lift(f)
        shock = bell(f, HIT, HIT + 12); goals = stand(D, off=vec(noise(f, 3, 1.1) * .03 * fight, .02 * E(f, 0, 6) + .05 * shock, z), lean=-8 * E(f, 0, 6) + noise(f, 4, 1.4) * 5 * fight + 12 * shock, twist=noise(f, 6, 1.4) * 9 * (fight + .3 * weak), hpitch=-7 * E(f, 1, 7) + 21 * E(f, OUT + 6, OUT + 16) * alive - 16 * shock, w=(.5 - .32 * g) * (.3 + .7 * alive), wh=.35 * (.12 + .88 * alive), wf=.6 * (1 - g))
        if g > 0 and held:
            goals.update(kicks(D, f, 1.25 * fight + .22 * weak, z - .05)); goals = {k: (t, w * (1 if k[0] not in 'AT' else .9 * fight + .16 * weak + .02)) for k, (t, w) in goals.items()}
        goals.update(arms_goal(D, f, E(f, 0, 7, 'out'), .32 * (1 - g)))
        pins = {}
        if held and g > 0:
            tgt = vec(noise(f, 61, 1.5) * .012 * fight, D - .03 + .03 * shock, z); cur = doll.p; pins = {k: cur[k].lerp(REST[k] + tgt, g if f < 12 else 1) for k in ('N', 'H0')}
            hr_ = rot(-4 + noise(f, 85, 1.5) * 9 * fight - 22 * shock + 20 * E(f, OUT + 6, OUT + 18) * alive + 26 * (1 - alive), noise(f, 86, 1.3) * 7 * fight + 13 * (1 - alive), noise(f, 87, 1.2) * 16 * fight + 13 * E(f, OUT + 6, OUT + 18) * alive); hc_ = REST['H0'] + tgt
            for k in ('H1', 'HF'): pins[k] = cur[k].lerp(hc_ + hr_ @ (REST[k] - REST['H0']), g if f < 12 else 1)
            for k in ('SL', 'SR', 'NF'): goals[k] = (REST[k] + tgt + (vec(0, .05, 0) * noise(f, 63, 1.3) * fight * (1 if k == 'SL' else -1)), .4)
        if f > LET: goals = lie((.1, D + .2, .12), (.35, 1, 0), (-.15, 0, 1), .08 * E(f, LET + 8, LET + 22) * (1 - .7 * E(f, LET + 36, LET + 50)), knee=(.04, .22), wh=.03)
        if f == LET + 1: doll.kick({'N': (.2, .55, 0), 'SL': (.2, .7, 0), 'SR': (.1, .4, 0), 'H1': (.2, .7, 0), 'NF': (.2, .5, 0)})
        aL_ = E(f, 8, 14) * (1 - E(f, HIT + 1, HIT + 6)); inn = E(f, HIT + 5, HIT + 11) * (1 - E(f, OUT - 3, OUT + 2)); aR_ = E(f, 8, 14) * (1 - E(f, OUT + 4, OUT + 14))
        def spec(aL, aR, dl): return grips(F, dl, 1, {'R': (aL[1], aL[2], .72), 'L': (aL[1], aL[2], .44)}) | ({'L': grips(F, dl, 1, {'L': (aR[1], aR[2], .58)})['L']} if inn > 0 else {})
        am = {'R': aR_, 'L': inn if inn > 0 else aL_}
        if 'aL' in st and max(am.values()) > 0:
            hg = spec(st['aL'], st['aR'], doll)
            for x in 'LR':
                if am[x] > 0: goals['W' + x] = (hg[x][0], .5 * am[x])
        doll.step(goals, pins, damp=settle(st, f)); P = doll.parts(); H = P['head']; C = P['chest']
        if held: st['C'], st['H'] = C.copy(), H.copy()
        # ---- left: the throat
        opn = lambda f: Hand(NECK.on(st['C']).w + vec(-.10, -.10, .03), NECK.on(st['C']).m, curls(4, 12, 7)); hl = phases(f, ready('L'), (0, 7, lambda f: choke(st['C'], st['H']), 'io', (-.06, -.02, 0)), (LET, LET + 6, opn, 'out'), (LET + 8, LET + 30, hang('L')))
        # ---- right: wind up, in, close on it, out
        hole = C @ HZ_; hw = C.to_3x3(); d_ = HD.normalized()
        wind = aim_hand(vec(.46, .0, 1.50), (-.22, 1, .05), (1, .2, .35), fist); into = lambda f: Hand((C @ HZ_) + d_ * (.035 + .012 * noise(f, 64, 3) * (f > HIT + 3)) + vec(0, 0, .012 * noise(f, 65, 3)) * (f > HIT + 3), aim_hand(vec(0, 0, 0), HD, HN, fist).m @ rot(0, 12 * noise(f, 66, 2.2) * E(f, HIT + 3, HIT + 6), 0), fist)
        closing = lambda f: Hand(into(f).w, into(f).m, [lerp(a, b, .93 + .07 * noise(f, 69, 2.5)) for a, b in zip(hold_f, fist)])
        pull = aim_hand(vec(.22, .30, 1.60), (-.26, 1, .10), (.75, .15, -.65), hold_f)
        shw = aim_hand(vec(.23, .31, 1.665), (-.42, 1, .16), (.18, .16, -1), hold_f); shw.w = shw.w + vec(0, 0, .010) * noise(f, 67, .7)
        tight = Hand(shw.w + nz3(f, 68, 5) * .004 * E(f, CRU - 8, CRU), shw.m, [lerp(a, b, .2) for a, b in zip(hold_f, crush_f)]); cr = Hand(shw.w + vec(0, 0, .015), shw.m, crush_f); flick = aim_hand(vec(.36, .30, 1.36), (.05, 1, .05), (.8, .1, .6), curls(6, 10, 7))
        hr = phases(f, ready('R'), (0, 12, aim_hand(vec(.42, .08, 1.22), (-.15, 1, .15), (.6, 0, .8), curls(40, 60))), (26, HIT - 5, wind), (HIT - 5, HIT, into, 'in'), (HIT + 6, HIT + 14, closing), (OUT - 1, OUT + 4, pull, 'out'), (OUT + 6, OUT + 18, shw), (CRU - 8, CRU - 1, tight), (CRU - 1, CRU + 2, cr, 'out'), (CRU + 20, CRU + 28, flick), (LET + 4, LET + 28, hang('R')))
        monster_arm(F, 'L', hl, (-1.1, .1, .95)); monster_arm(F, 'R', hr, (lerp(1.1, .8, E(f, OUT, OUT + 14)), -.1, lerp(1.25, .7, E(f, OUT, OUT + 14)))); st['aL'], st['aR'] = F.arm['L'], F.arm['R']
        hands = None
        if max(am.values()) > 0: hg = spec(F.arm['L'], F.arm['R'], doll); hands = {x: hg[x][:3] + (am[x],) for x in 'LR'}
        survivor(F, doll, hands, {x: 18 + 52 * am[x] for x in 'LR'}); feet(F)
        # ---- the heart
        sc = scream(f, E(f, 1, 5) * (1 - .6 * E(f, HIT + 8, OUT)) * (1 + .3 * shock)) if f < CRU else {'VMouth': (1.1, 1, 2.0)}
        if f >= HIT: sc |= {'VHole': 1, 'VMouthBlood': (1, 1, E(f, HIT + 8, OUT + 16))}
        if f >= HIT + 2: sc['VSoak'] = (1, 1, max(.02, E(f, HIT + 2, OUT + 10, 'out')))
        if f > OUT: sc['VSoakLow'] = (1, 1, E(f, OUT, OUT + 40, 'out'))
        if f > 3: k = 1 - E(f, CRU + 4, CRU + 12); sc |= {'VEye.' + x: (1 + .12 * k, 1, 1 + .4 * k) for x in 'LR'}; sc |= {'VPupil.' + x: 1 - .25 * k for x in 'LR'}
        Hw = T4(hr.w, hr.m); cw = Hw @ cen
        if OUT - 6 <= f < CRU + 1:
            s = hs * beat_s(f) * (1 - .3 * E(f, CRU - 6, CRU)); hm = T4(cw, hr.m @ hq); put(F, 'Heart', hm, (s, s * .98, s * (1 + .15 * E(f, CRU - 6, CRU))))
            if OUT - 1 <= f < OUT + 9:      # what still held it in
                for k, (x, y) in enumerate(((-.012, .0), (.012, .01), (.0, -.012), (.02, .0))):
                    br = OUT + 3 + k * 1.7
                    if f < br: strand(F, k, C @ (HZ_ + vec(x, .03, y)), hm @ vec(x * .8, 0, .06), .006 * (1 - .65 * E(f, OUT - 1, br)))
        if f >= CRU:
            fall = f - CRU - 24
            if fall < 0: put(F, 'HeartMush', T4(cw + hr.m @ vec(0, -.004, .026) * E(f, CRU, CRU + 3), hr.m), lerp(.5, .80, E(f, CRU, CRU + 3, 'out'))); st['mp'] = cw.copy()
            else: p, _ = ballistic(st['mp'], vec(.35, .25, -.1), fall, .022); put(F, 'HeartMush', T4(p, rot(200 * min(fall, 18) / 30, 40, 0)), (.95, .95, .95) if p.z > .023 else (1.35, 1.35, .6)); st.setdefault('ml', f) if p.z <= .0221 else None
            if st.get('ml') == f: ev.append(snd(f, 'squelch'))
        hc = H @ HC; look = lerp(hc + vec(0, 0, -.12), hole.lerp(hc, .35), E(f, 30, HIT - 2)); look = look.lerp((cw + vec(0, .1, .02)).lerp(hc, .42), E(f, OUT + 2, OUT + 16) * (1 - E(f, CRU + 8, CRU + 20))); look = look.lerp(hc.lerp(doll.p['P'], .4), E(f, LET, LET + 18))
        cam(F, f, look, pos=vec(0, .03 * E(f, HIT - 5, HIT) * (1 - E(f, OUT, OUT + 5)), 0), shake=.15 * fight + .2 * E(f, HIT + 4, HIT + 8) * (1 - E(f, OUT - 2, OUT + 4)), lag=.26)
        thud(doll, st, ev, f)
        if f == LET + 30: ev.append(dict(f=f, type='pool', at='fx_hole', r=.5, grow=2.0))
        fr.append(finish(F, sc))
    return fr, ev

def k_half():
    D = .76; doll = Doll(D); cam = Cam(); st = {}; fr = []; UP = 34; PULL = 42; RIP = 74; THR = 122; L = 200
    ev = [snd(1, 'scream'), snd(7, 'grab'), snd(14, 'strain'), snd(24, 'scream2'), snd(PULL + 2, 'strain'), snd(52, 'crack'), bld(52, 'fx_bot', 14, (0, -.6, -.3), .7), flow(54, 'fx_bot', .7, 22), snd(58, 'scream2'), snd(64, 'squelch'), bld(64, 'fx_top', 18, (0, -.6, -.4), .8), flow(64, 'fx_top', .4, 40),
          dict(f=RIP, type='vis', show=['VictimTop', 'VictimBot'], hide=['VictimBody']), snd(RIP, 'rip'), snd(RIP + 1, 'splat'), bld(RIP, 'fx_top', 80, (-.6, -.9, -.2), 1.7), bld(RIP, 'fx_bot', 80, (.6, -.9, -.2), 1.7), dict(f=RIP, type='hurt', k=.85), screen(RIP + 3, 1, 22), screen(RIP + 14, .6, 10), screen(RIP + 27, .4, 7),
          flow(RIP + 1, 'fx_top', 1.5, 60, (.3, -.5, -.3)), flow(RIP + 1, 'fx_bot', 1.5, 60, (-.3, -.5, -.3)), flow(RIP + 40, 'fx_top', 1.6, 20), flow(RIP + 40, 'fx_bot', 1.6, 20), snd(RIP + 20, 'squelch'), snd(RIP + 34, 'whimper'), snd(THR - 2, 'growl'), snd(170, 'roar')]
    GC = body_grip('L', (0, 0, 1.29), (-1, 0, 0), (0, 1, 0), gap=.021, thumb=42, spread=7); GT = body_grip('R', (-.1, -.004, .77), (-1, 0, 0), (0, 1, 0), gap=.021, thumb=42, spread=6)
    c0, h0 = vec(0, 0, 1.27), vec(-.05, 0, .92); OV = rot(24) @ rot(0, -90, 0)
    zz = Ch((6, 0), (12, .03), (22, .55), (UP, .98), (PULL, .95), (58, .97), (RIP - 1, .99), (RIP + 4, 1.0), (100, .96), (THR - 8, .93), (THR, 1.0))
    sep = Ch((UP, 0), (PULL, .0), (50, .015), (54, .03), (62, .04), (66, .055), (RIP - 1, .075), (RIP + 5, .54, 'out'), (92, .50), (THR - 7, .40), (THR, .72, 'in'))
    turn = Ch((9, 0), (20, .42), (UP, 1)); cam.hit(7, .7, 5); cam.hit(52, .8, 4); cam.hit(RIP, 2.4, 8); cam.hit(170, .7, 18)
    def chestM(f):
        t = turn(f); up = E(f, 9, UP); R_ = slerp3(I3, OV, t) @ rot(noise(f, 61, 1.3) * 4 * (f < RIP), 0, 0); s = sep(f); p = vec(lerp(0, -.215, up) - s / 2, lerp(D - .02, .66, up) + .02 * noise(f, 62, 1.2) * (f < RIP), 1.27 + zz(f) + .012 * noise(f, 64, 3) * E(f, PULL, PULL + 5) * (f < RIP))
        tilt = 12 * E(f, RIP, RIP + 6); return T4(p, rot(0, -tilt * 0 + tilt, 0) @ R_) @ T4(-c0, I3)
    def hipsM(f):
        R_ = OV; s = sep(f); p = vec(-.215 + .35 + s / 2, .66, 1.27 + zz(f) - .0 + .012 * noise(f, 65, 3) * E(f, PULL, PULL + 5) * (f < RIP)); tilt = -12 * E(f, RIP, RIP + 6); return T4(p, rot(0, tilt, 0) @ R_) @ T4(-vec(0, 0, .92), I3)
    guts = None
    for f in range(L + 1):
        F = Frame(); g = E(f, 6, 11); held = f <= THR; torn = f >= RIP; fight = g * (1 - E(f, RIP, RIP + 5)); weak = E(f, RIP + 4, RIP + 12) * (1 - E(f, RIP + 34, THR - 4))
        goals, pins = {}, {}
        if f < 12: goals = stand(D, off=vec(0, .03 * E(f, 0, 6), 0), lean=-8 * E(f, 0, 6), hpitch=-8 * E(f, 1, 7), w=.5 * (1 - g), wf=.6 * (1 - g)); goals.update(arms_goal(D, f, E(f, 0, 6, 'out'), .34 * (1 - .4 * g), spread=.26))
        ct = E(f, 24, UP)      # the right hand catches the thigh
        if held and g > 0:
            Cm = chestM(f); pins = {k: doll.p[k].lerp(Cm @ REST[k], g if f < 12 else 1) for k in ('N', 'NF', 'SL', 'SR')}
            if f >= 20:
                Hm = hipsM(f); gp = {k: Hm @ REST[k] for k in ('P', 'PF', 'HL', 'HR', 'KR')}
                if f < UP: goals.update({k: (t, .5 * E(f, 20, UP)) for k, t in gp.items()})
                else: pins.update({k: doll.p[k].lerp(t, E(f, UP - 1, UP + 5)) for k, t in gp.items()})
            hh = Cm if f < UP else T4(Cm.translation, Cm.to_3x3())
            for k in HEAD: goals[k] = (hh @ (rot(-14 + 10 * noise(f, 66, 1.4) * fight, 0, 22 * noise(f, 67, 1.1) * fight + (30 if torn else 0)) @ (REST[k] - REST['N']) + REST['N']), .28 * fight + .10 * weak + .02)
            if f > 12:     # arms beat at you, the free leg kicks
                for x, X in (('L', 1), ('R', -1)):
                    n = nz3(f, 40 + X, 2.1); goals['W' + x] = (vec(-.42 - .1 * X, .30, Cm.translation.z + 1.02 + .0 - .25 * X * 0) * 0 + Cm @ vec(X * .30, -.42, 1.40) + n * .17 * (fight + .4 * weak), .26 * fight + .10 * weak)
                if f > 20: h_ = hipsM(f); goals['AL'] = (h_ @ (vec(.18, -.22, .30) + nz3(f, 45, 2.0) * .22), .20 * fight); goals['AR'] = (h_ @ (vec(-.12, .12, .20) + nz3(f, 47, 2.2) * .16), .16 * fight)
        if f == RIP: doll.split(); [doll.kick({k: v}) for k, v in {'AL': (.8, .3, -.4), 'AR': (.9, .2, -.6), 'WL': (-.6, -.4, -.9), 'WR': (-.6, -.4, -.9)}.items()]
        if f == THR + 1:
            up_ = ('N', 'NF', 'SL', 'SR', 'U', 'H0', 'H1', 'HF', 'EL', 'ER', 'WL', 'WR'); vt, vb = vec(-1.35, 1.0, .1), vec(1.35, 1.0, .1)
            for k in doll.p: v = vt if k in up_ else vb; doll.q[k] = doll.p[k] - v / 30 / 5
            doll.kick({'H1': (0, .5, -.5), 'AL': (.3, 0, .5), 'AR': (.3, 0, .4)})
        doll.step(goals, pins, damp=.985 if 'thud' not in st else .985 - .07 * E(f, st['thud'], st['thud'] + 14)); P = doll.parts(); H = P['head']; C, HP = P['chest'], P['hips']
        if held: st['C'], st['T'] = C.copy(), P['thigh.R'].copy()
        # ---- the guts come out
        if torn:
            tp = lambda x, y: C @ vec(x, y, 1.035); bt = lambda x, y: HP @ vec(x, y, 1.075)
            if guts is None: guts = [Gut(0, tp(.03, -.02), bt(.03, -.02)), Gut(1, tp(-.05, -.01), bt(-.05, -.01)), Gut(2, tp(0, .02), bt(0, .02)), Gut(3, bt(.05, -.03), tp(.05, -.03))]
            n = f - RIP; guts[0].step(tp(.03, -.02), bt(.03, -.02) if n < 34 else None, F); guts[1].step(tp(-.05, -.01), bt(-.05, -.01) if n < 7 else None, F); guts[2].step(tp(0, .02), bt(0, .02) if n < 4 else None, F); guts[3].step(bt(.05, -.03), tp(.05, -.03) if n < 5 else None, F)
            if n in (5, 7): ev.append(snd(f, 'squelch'))
        # ---- hands
        rel = lambda G, X: Hand(G.w + vec(X * .07, .06, .04), G.m, curls(0, 6, 8)); hl = phases(f, ready('L'), (0, 7, lambda f: GC.on(st['C']), 'io', (-.10, -.02, -.06)), (THR, THR + 4, lambda f: rel(GC.on(st['C']), -1), 'out'), (THR + 6, THR + 38, hang('L')))
        hr = phases(f, ready('R'), (6, 20, aim_hand(vec(.36, .34, 1.45), (.0, 1, .35), (.35, .3, -1), curls(16, 22, 6))), (20, UP, lambda f: GT.on(P['thigh.R'] if f <= THR else st['T'])), (THR, THR + 4, lambda f: rel(GT.on(st['T']), 1), 'out'), (THR + 6, THR + 38, hang('R')))
        ez = lerp(1.0, 1.35, E(f, 14, UP) * (1 - E(f, THR, THR + 14))); monster_arm(F, 'L', hl, (-1.1, .1 - .5 * E(f, THR, THR + 14), ez)); monster_arm(F, 'R', hr, (1.1, .1 - .5 * E(f, THR, THR + 14), ez))
        survivor(F, doll, None, {x: 20 + 18 * noise(f, 48, 2) * fight for x in 'LR'}); feet(F)
        sc = scream(f, E(f, 1, 5) * (1 + .3 * E(f, 50, RIP - 1))) if not torn else {'VMouth': (1.15, 1, 1.5 + 2.2 * weak * (.6 + .4 * noise(f, 80, 1.5))), 'VStumpT': 1, 'VStumpB': 1, 'VMouthBlood': (1, 1, E(f, RIP, RIP + 22))}
        if f > 3: k = 1 - .8 * E(f, THR - 20, THR); sc |= {'VEye.' + x: (1 + .12 * k, 1, 1 + .4 * k) for x in 'LR'}; sc |= {'VPupil.' + x: 1 - .25 * k for x in 'LR'}
        hc = H @ HC; mid_ = (C @ vec(0, 0, 1.12)).lerp(HP @ vec(0, 0, 1.0), .5); look = lerp(hc + vec(0, 0, -.09), mid_ + vec(-.04, 0, .0), E(f, 9, 28)); fell = E(f, THR + 1, THR + 22); look = look.lerp(vec(0, 1.15, .75), E(f, THR + 1, THR + 14)).lerp(vec(0, 1.3, .35), fell)
        mdl = (doll.p['N'] + doll.p['P']) / 2; look = look.lerp(vec(mdl.x, mdl.y - .05, .1), E(f, THR + 16, THR + 34)) + vec(-.22, 0, 0) * bell(f, THR + 22, THR + 48) + vec(.22, 0, 0) * bell(f, THR + 42, THR + 72)
        cam(F, f, look, pos=vec(0, -.10 * E(f, 14, UP) * (1 - E(f, THR, THR + 14)), -.10 * E(f, 14, UP) * (1 - E(f, THR, THR + 14))), shake=.14 * fight + .35 * E(f, PULL, RIP - 1) * (not torn), lag=.24)
        if torn and f > THR and 'thud' not in st and min(doll.p['N'].z, doll.p['P'].z) < .18: st['thud'] = f; ev.append(dict(f=f, type='thud')); ev.append(dict(f=f + 3, type='thud')); ev.append(snd(f, 'squelch')); ev.append(dict(f=f + 5, type='pool', at='fx_top', r=.42, grow=1.6)); ev.append(dict(f=f + 7, type='pool', at='fx_bot', r=.42, grow=1.6))
        fr.append(finish(F, sc))
    return fr, ev

def k_feast():
    D = .74; doll = Doll(D); st = {}; fr = []; SL = 23; OPEN = 50; BITE = 60; RIP = 88; L = 206
    ev = [snd(1, 'scream'), snd(6, 'grab'), dict(f=SL, type='thud'), dict(f=SL, type='hurt', k=.35), snd(SL + 1, 'punch'), snd(SL + 7, 'scream2'), snd(38, 'growl'), snd(OPEN, 'roar'), snd(BITE, 'crunch'), snd(BITE + 1, 'squelch'), dict(f=BITE, type='hurt', k=.7), bld(BITE, 'fx_bite', 46, (0, -.7, 1.0), 1.0), screen(BITE + 1, .7, 10), flow(BITE + 1, 'fx_bite', .9, 40, (.1, -.6, .9)), snd(BITE + 5, 'scream2'), snd(BITE + 12, 'squelch'), snd(BITE + 19, 'squelch'),
          snd(RIP, 'rip'), bld(RIP, 'fx_bite', 70, (0, -.9, 1.5), 1.3), screen(RIP + 1, .8, 12), dict(f=RIP, type='hurt', k=.7), flow(RIP + 1, 'fx_bite', .45, 80, (-.1, -.5, 2.6)), flow(RIP + 20, 'fx_bite', .3, 70, (-.1, -.45, 2.1)), flow(RIP + 38, 'fx_bite', .3, 60, (-.1, -.4, 1.5)), flow(RIP + 58, 'fx_bite', .3, 40, (0, -.3, .9)), flow(RIP + 4, 'fx_bite', 3.4, 16), dict(f=RIP + 8, type='pool', at='fx_bite', r=.62, grow=3.2), snd(RIP + 14, 'whimper'), snd(RIP + 34, 'squelch'), snd(178, 'growl')]
    LM = Matrix(((0, 0, -1), (1, 0, 0), (0, -1, 0)))      # on their back, head to your left, chest up
    chT = Ch((6, 0), (12, .08), (17, .5), (SL, 1, 'in'))
    c1 = vec(-.32, .80, .125)
    def chestM(f):
        t = E(f, 9, SL, 'io'); R_ = slerp3(I3, LM, t) @ rot(0, 0, 0); p0 = vec(0, D - .02, 1.46); p = p0.lerp(c1, E(f, 10, SL, 'io')) + vec(-.05, .02, .10) * bell(f, 8, SL); p = vec(p.x, p.y, lerp(1.46 + .06 * bell(f, 7, 15), c1.z, E(f, 11, SL, 'in')))
        w = E(f, SL, SL + 4) * (1 - E(f, RIP + 10, RIP + 60)); return T4(p + vec(noise(f, 61, 1.4) * .014, noise(f, 62, 1.4) * .012, abs(noise(f, 63, 1.4)) * .018) * w, R_ @ rot(noise(f, 64, 1.3) * 5 * w, noise(f, 65, 1.5) * 6 * w, 0)) @ T4(-REST['N'], I3)
    ga = body_grip('R', (.05, 0, 1.25), (0, -1, 0), (.08, 0, 1), gap=.021, thumb=30, spread=8); gb = body_grip('R', (.02, 0, 1.27), (0, -1, 0), (.62, 0, .78), gap=.021, thumb=30, spread=8)
    nk = NECK
    hp_ = head_grip('L', (-1, -.10, .30), (.35, -.72, .62))
    bw = OB['VBite'].matrix_world.to_translation(); bn = vec(-.8, -.55, .12).normalized()
    turn = Ch((26, 0), (40, 46), (OPEN, 54), (BITE, 52), (RIP, 56), (RIP + 6, 40, 'out'), (150, 34), (L, 34))
    hits = [(7, .7, 5), (SL, 2.0, 5), (BITE, 1.4, 6), (RIP, 2.0, 7)]; lookp = None
    for f in range(L + 1):
        F = Frame(); g = E(f, 5, 10); down = f >= SL; bit = E(f, BITE, BITE + 2); alive = 1 - E(f, RIP + 6, RIP + 66); fight = g * (1 - .55 * E(f, RIP, RIP + 20)) * alive; dying = E(f, RIP, RIP + 8) * alive
        goals = stand(D, off=vec(0, .03 * E(f, 0, 6), 0), lean=-7 * E(f, 0, 6), hpitch=-7 * E(f, 1, 6), w=.5 * (1 - E(f, 8, 14)), wf=.6 * (1 - E(f, 8, 13))) if f < 14 else {}
        if f < 12: goals.update(arms_goal(D, f, E(f, 0, 6, 'out'), .32))
        Cm = chestM(f); pins = {}
        if g > 0:
            hold = 1 if f < RIP + 24 else 1
            pins = {k: doll.p[k].lerp(Cm @ REST[k], g if f < 11 else 1) for k in ('N', 'NF', 'SL', 'SR')} if f < 176 else {}
        if f > 10:
            t = E(f, 11, SL); Hh = Cm @ T4(REST['N'], rot(0, 0, turn(f)) @ rot(-6, 10 * E(f, 30, 44), 0)) @ T4(-REST['N'], I3)
            for k in HEAD: goals[k] = (Hh @ REST[k] + nz3(f, 70, 2.4) * .012 * fight, (.30 + .25 * E(f, 30, 40)) * (.25 + .75 * max(fight, 1 - E(f, 150, 176))))
            goals['P'] = (vec(.17, .80, .125 + .05 * abs(noise(f, 71, 1.7)) * fight), .30 * t); goals['PF'] = (vec(.17, .80, .245), .16 * t)
            goals['HL'] = (vec(.20, .90, .12), .16 * t); goals['HR'] = (vec(.20, .70, .12), .16 * t)
            for x, X in (('L', 1), ('R', -1)):      # legs thrash, then slower, then not
                tm = f if f < RIP + 10 else RIP + 10 + 62 * (1 - (1 - min(1, (f - RIP - 10) / 100)) ** 1.9) * .62; c_ = math.sin(tm * .42 + (0 if X > 0 else 2.6)); c2 = noise(tm, 75 + X, 1.6); k_ = max(fight, 0) if f < RIP else lerp(1, .0, E(f, RIP + 12, RIP + 78))
                y = .80 + X * .13; foot = vec(.99 - .34 * (c_ * .5 + .5) * k_ - .03, y + .06 * c2 * k_, .09 + .26 * max(0, c_) * k_); knee = vec(.60 - .08 * k_, y + .02 * X, .12 + .30 * (c_ * .5 + .5) * k_ + .03)
                goals['A' + x] = (foot, .34 * t * (.15 + .85 * k_)); goals['K' + x] = (knee, .30 * t * (.15 + .85 * k_)); goals['T' + x] = (foot + vec(.05, X * .02, .11), .12 * t)
        if f in (174, 183): doll.kick({'AR': (.1, -.2, .9), 'KR': (0, 0, .8)})
        # ---- you: drop on to them, lean in, tear, sit back up
        BW = doll.parts(); wound = BW['chest'] @ bw; wn = (BW['chest'].to_3x3() @ bn).normalized()
        sit = vec(-.14, .16, 1.02); near = wound + vec(-.02, -.40, .34); bite_p = wound + wn * .165 + vec(.0, -.01, .012); sh = nz3(f, 77, 3.2) * .022 * E(f, BITE + 4, BITE + 8) * (f < RIP) + vec(.030 * math.sin((f - BITE) * .75), 0, 0) * E(f, BITE + 6, BITE + 10) * (f < RIP)
        up1 = vec(-.16, .10, .80); up2 = vec(.06, -.10, 1.16)
        cp = vec(0, 0, 1.95).lerp(vec(-.06, .02, 1.70), E(f, 7, 14)).lerp(sit, E(f, 12, SL + 3)).lerp(near, E(f, 40, OPEN + 1)).lerp(bite_p, E(f, OPEN + 1, BITE, 'in')) + sh
        cp = cp.lerp(up1, E(f, RIP - 1, RIP + 7, 'out')).lerp(up2, E(f, RIP + 16, RIP + 40))
        # ---- their arms: one hand on your wrist, one going for your eyes
        cl = E(f, SL + 3, SL + 9) * (1 - E(f, RIP + 2, RIP + 22)); sw = .5 + .5 * math.sin(f * .55); face_ = cp + vec(.10, .17, -.17) if f < BITE - 4 else cp + vec(.22, .20, .10); amt = E(f, SL + 2, SL + 8) * (1 - E(f, RIP + 10, RIP + 34))
        if cl > 0: goals['WL'] = (face_.lerp(doll.p['SL'] + vec(.1, -.05, .42), 1 - sw) + nz3(f, 78, 2) * .03, .30 * cl)
        if 'aR' in st and amt > 0: hg = grips(F, doll, amt, {'R': (st['aR'][1], st['aR'][2], .62)}); goals['WR'] = (hg['R'][0], .5 * amt)
        doll.step(goals, pins, damp=.985 - .05 * E(f, RIP + 60, RIP + 84)); P = doll.parts(); H = P['head']; C = P['chest']
        # ---- your arms, from shoulders that stay behind your eyes
        rz = max(-1.17, cp.z - 1.95); root = vec(cp.x * .8, min(cp.y - .10 - .10 * E(f, 44, BITE), .34) * E(f, 7, SL), rz)
        gR = lambda f: ga.lerp(gb, E(f, 11, SL)).on(P['chest']); gL = lambda f: choke(P['chest'], P['head']); gH = lambda f: hp_.on(P['head'])
        rest_ = aim_hand(root + vec(-.42, .52, 1.05), (.1, 1, -.35), (-.2, .3, 1), curls(18, 24)); hr = phases(f, ready('R'), (0, 6, gR, 'io', (.04, -.05, 0)))
        hl = phases(f, ready('L'), (0, 6, gL, 'io', (-.06, -.02, 0)), (13, SL + 3, gH, 'io', (-.02, -.05, .04)))
        monster_arm(F, 'R', hr, (lerp(1.1, .75, E(f, 10, SL)), -.1, 1.15), root); monster_arm(F, 'L', hl, (-1.2, .0, 1.2), root); st['aR'] = F.arm['R']
        hands = {'R': grips(F, doll, amt, {'R': (F.arm['R'][1], F.arm['R'][2], .62)})['R']} if amt > 0 else None
        survivor(F, doll, hands, {'R': 18 + 52 * amt, 'L': 30 - 14 * cl})
        kn = E(f, 9, SL); br = vec(cp.x * .5, -.12, -.60) * kn; body(F, br, 0); [monster_leg(F, x, foot_home(x, vec(0, 0, 0)).lerp(vec((.24 if x == 'R' else -.24), -.62, .09), kn), rot(-50 * kn), br, knee=None if kn == 0 else (vec((.26 if x == 'R' else -.26), 1.2, .5) if kn < .5 else vec((.3 if x == 'R' else -.3), .8, -.6))) for x in 'LR']
        # ---- eyes
        hc = H @ HC; wd = C @ bw; tgt = lerp(hc + vec(0, 0, -.09), hc + vec(.05, 0, 0), E(f, 8, SL)); tgt = tgt.lerp(wd, E(f, 40, OPEN + 2)); tgt = tgt.lerp(wd.lerp(hc, .45), E(f, RIP, RIP + 5) * (1 - E(f, RIP + 16, RIP + 36))).lerp(vec(.40, .80, .14), E(f, RIP + 16, RIP + 40)).lerp(vec(.12, .80, .10), E(f, 160, 184))
        lookp = tgt.copy() if lookp is None else lookp.lerp(tgt, .30 if f < BITE - 6 or f > RIP + 8 else .75)
        CW = cam_at(F, cp, lookp, f, shake=.12 * fight * (f < BITE) + .5 * bit * (f < RIP), roll=-9 * E(f, OPEN, BITE) * (1 - E(f, RIP, RIP + 8)), hits=hits)
        # ---- your teeth
        o = Ch((40, .17), (OPEN + 2, .092), (BITE - 2, .098), (BITE + 1, .040, 'in'), (BITE + 8, .036), (BITE + 14, .043), (BITE + 20, .034), (RIP, .031), (RIP + 14, .034), (RIP + 26, .052), (RIP + 34, .056), (RIP + 38, .098, 'out'), (RIP + 46, .17))(f)
        if 40 < f < RIP + 46: put(F, 'MFangU', CW @ T4(vec(0, o + .004, 0), rot(0))); put(F, 'MFangL', CW @ T4(vec(0, -o - .004, 0), rot(0)))
        if f >= RIP - 1:
            cm = CW @ T4(vec(.004, -.002 + .016 * E(f, RIP + 14, RIP + 26), -.152), rot(24 + 5 * noise(f, 79, 1.5), 8, 9)); DR = RIP + 36
            if f <= DR: put(F, 'Chunk', cm, .95); st['cp'] = cm.copy()
            else:
                p, t = ballistic(st['cp'].translation, vec(.05, .45, -.1), f - DR, .02); m = st['cp'].to_3x3() @ rot(260 * t, 0, 40 * t); put(F, 'Chunk', T4(p, m if p.z > .021 else rot(8, 0, 30)))
                if p.z <= .021 and 'cl' not in st: st['cl'] = f; ev.append(snd(f, 'squelch'))
            if f < RIP + 7:
                for k in range(6): b = RIP + 1.5 + k * .55; a_ = wd + C.to_3x3() @ vec(0, (k - 2.5) * .008, (k % 3 - 1) * .012); strand(F, k, a_, cm @ vec((k - 2.5) * .009, 0, -.02), .006 * (1 - .7 * E(f, RIP, b))) if f < b else None
        sc = scream(f, (E(f, 1, 5) + .35 * bit * (f < RIP)) * (1 - .72 * E(f, RIP + 4, RIP + 30))) if alive > .02 else {'VMouth': (1.1, 1, 2.2)}
        if f >= BITE + 1: sc |= {'VBite': 1}
        if f > RIP: sc |= {'VMouthBlood': (1, 1, E(f, RIP + 4, RIP + 30))}
        if f > 3: k = 1 - .9 * E(f, RIP + 40, RIP + 70); sc |= {'VEye.' + x: (1 + .12 * k, 1, 1 + .38 * k) for x in 'LR'}; sc |= {'VPupil.' + x: 1 - .22 * k for x in 'LR'}
        fr.append(finish(F, sc))
    return fr, ev
