# The choke: one hand round the neck, off the ground, five seconds, then the hand closes. Runs inside anim.py (same helpers as anim2).
def k_choke():
    TH = 56; NC = vec(0, -.004, 1.512)
    side = [(BODY.ray_cast(NC + vec(math.cos(a), math.sin(a), 0) * .4, vec(-math.cos(a), -math.sin(a), 0))[0] - NC).length for a in (0, math.pi / 2, math.pi, -math.pi / 2)]; NR = sum(side) / 4
    ring = lambda q: math.hypot(q.x - NC.x, q.y - NC.y) - NR      # just the neck: the fingers must not stop at the hair or the shoulders
    D = .72; doll = Doll(D); cam = Cam(); st = {}; fr = []; GR = 9; CRU = GR + 150; LET = CRU + 30; L = LET + 58
    ev = [snd(1, 'scream'), snd(7, 'grab'), dict(f=GR + 3, type='choke', dur=(CRU - GR) / 30), snd(GR + 3, 'choke'), snd(22, 'strain'), snd(84, 'growl'), snd(CRU - 16, 'strain'),
          snd(CRU, 'neckcrush'), dict(f=CRU, type='hurt', k=.7), bld(CRU + 1, 'fx_mouth', 34, (0, -1.3, .5), .7), screen(CRU + 2, .6, 9), flow(CRU + 2, 'fx_mouth', 2.6, 26), snd(CRU + 13, 'crunch'), snd(LET + 34, 'growl')]
    GRIP = body_grip('L', (0, -.004, 1.512), (-math.sin(R(TH)), -math.cos(R(TH)), 0), (-math.cos(R(TH)), math.sin(R(TH)), .12), gap=.021, thumb=60, dist=ring)
    SMALL = lambda q: ring(q) + .026          # the neck, with the life squeezed out of it
    TIGHT = body_grip('L', (0, -.004, 1.512), (-math.sin(R(TH)), -math.cos(R(TH)), 0), (-math.cos(R(TH)), math.sin(R(TH)), .12), gap=.021, thumb=60, dist=SMALL).f
    def thumb(h, press):
        """the thumb lies across the windpipe: of all the places its claw could rest, the one that keeps it off the face and out of the neck"""
        best = None
        for a in range(-115, 25, 5):
            for z in (1.49, 1.50, 1.515, 1.53, 1.545):
                t = vec(NC.x + (NR + .006 - press) * math.cos(R(a)), NC.y + (NR + .006 - press) * math.sin(R(a)), z); point_finger('L', h, 0, t); b, _, j, _, e, _ = finger_fk('L', h, 0); fold = -h.f[0][2]
                c = 150 * max(0, .012 - press - min([ring(j.lerp(e, u / 8)) for u in range(8)] + [ring(b.lerp(j, u / 6)) + .006 for u in range(2, 7)])) + 30 * max(0, max(j.z, e.z) - 1.56) + 2 * max(0, fold - R(88)) + 2 * abs(j.z - 1.525) + .25 * abs(R(a + 55))
                if best is None or c < best[0]: best = (c, h.f[0], a, z, j.z, round(math.degrees(fold)))
        h.f[0] = best[1]; return vec(NC.x + (NR - .016) * math.cos(R(best[2])), NC.y + (NR - .016) * math.sin(R(best[2])), best[3])
    deep = thumb(GRIP, 0); th = Hand(GRIP.w, GRIP.m, TIGHT); point_finger('L', th, 0, deep); y0 = GRIP.f[0][0]; y1 = th.f[0][0]; th.f[0] = (y0 + (y1 - y0 + math.pi) % (2 * math.pi) - math.pi,) + th.f[0][1:]; TIGHT = th.f; BENT.clear()
    lift = Ch((GR, 0), (15, .03), (30, .27), (60, .25), (CRU - 20, .27), (CRU - 1, .30), (CRU + 3, .27, 'out'), (LET, .25))
    near = Ch((GR, 0), (30, 0), (76, 0), (100, -.07), (LET, -.07))      # pulls them in to watch
    cam.hit(7, .7, 5); cam.hit(CRU, 1.9, 6); cam.hit(CRU + 13, .8, 5)
    pulse = lambda f: .5 + .5 * math.sin((f - GR) * .42)
    for f in range(L + 1):
        F = Frame(); g = E(f, 6, 12); held = f <= LET; alive = 1 - E(f, CRU, CRU + 3); z = lift(f); dy = near(f)
        air = 1 - .82 * E(f, 78, CRU - 14); jolt = bell(f, 104, 116) + bell(f, 128, 137) + 1.1 * bell(f, CRU - 9, CRU + 1)     # it fades, with a last few fits
        fight = g * alive * min(1.1, air + .5 * jolt); sq = E(f, CRU - 1, CRU + 3, 'out'); limp = E(f, CRU + 1, CRU + 12)
        goals = stand(D, off=vec(noise(f, 3, 1.1) * .035 * fight, dy + .02 * E(f, 0, 6), z), lean=-7 * E(f, 0, 6) + noise(f, 4, 1.5) * 6 * fight, twist=noise(f, 6, 1.4) * 11 * fight, hpitch=-8 * E(f, 1, 7), w=(.5 - .22 * g) * (.12 + .88 * alive), wh=.4 * (.3 + .7 * alive), wf=.6 * (.3 + .7 * alive))
        if g > 0 and held:
            goals.update(kicks(D, f, 1.2 * fight, z - .05)); goals = {k: (t, w * (1 if k[0] not in 'AT' else .9 * fight + .02)) for k, (t, w) in goals.items()}
        goals.update(arms_goal(D, f, E(f, 0, 7, 'out'), .32 * (1 - g)))
        pins = {}
        if held and g > 0:
            tgt = vec(noise(f, 61, 1.5) * .014 * fight, D - .02 + dy, z); cur = doll.p; pins = {k: cur[k].lerp(REST[k] + tgt, g if f < 13 else 1) for k in ('N', 'H0')}
            hr_ = rot(-9 * alive * E(f, GR, 30) + noise(f, 85, 1.5) * 8 * fight + 13 * limp, noise(f, 86, 1.3) * 8 * fight + 25 * limp + 5 * E(f, 100, CRU), noise(f, 87, 1.2) * 15 * fight - 12 * limp); hc_ = REST['H0'] + tgt
            for k in ('H1', 'HF'): pins[k] = cur[k].lerp(hc_ + hr_ @ (REST[k] - REST['H0']), g if f < 13 else 1)
            for k in ('SL', 'SR', 'NF'): goals[k] = (REST[k] + tgt + vec(0, .05, 0) * noise(f, 63, 1.3) * fight * (1 if k == 'SL' else -1), .4)
        if f > CRU: doll.neck_loose = .45 * E(f, CRU, CRU + 4)
        if f > LET: goals = lie((.1, D + .2, .12), (.35, 1, 0), (-.15, 0, 1), .08 * E(f, LET + 8, LET + 22) * (1 - .7 * E(f, LET + 34, LET + 48)), knee=(.04, .22), wh=.03)
        if f == LET + 1: doll.kick({'N': (.2, .55, 0), 'SL': (.2, .7, 0), 'SR': (.1, .4, 0), 'H1': (.25, .45, 0), 'NF': (.2, .5, 0)})
        # both hands claw at its wrist, then slip off one after the other
        am = {'R': E(f, 9, 16) * (1 - E(f, 118, 128)), 'L': E(f, 11, 19) * (1 - E(f, CRU, CRU + 6))}
        spec = lambda aL, dl: grips(F, dl, 1, {'R': (aL[1], aL[2], .60), 'L': (aL[1], aL[2], .44)})
        if 'aL' in st and max(am.values()) > 0:
            hg = spec(st['aL'], doll)
            for x in 'LR':
                if am[x] > 0: goals['W' + x] = (hg[x][0], .5 * am[x])
        doll.step(goals, pins, damp=settle(st, f)); P = doll.parts(); H = P['head']; C = P['chest']
        if held: st['C'], st['H'] = C.copy(), H.copy()
        def hold(f):
            h = GRIP.on(st['C']); k = .10 * pulse(f) * alive + .9 * sq; h.f = [lerp(a, b, k) for q, (a, b) in enumerate(zip(h.f, TIGHT))]; h.w = h.w + nz3(f, 68, 6) * .003 * E(f, CRU - 26, CRU) * alive; return h
        opn = lambda f: Hand(NECK.on(st['C']).w + vec(-.10, -.10, .03), NECK.on(st['C']).m, curls(4, 12, 7))
        hl = phases(f, ready('L'), (0, 7, hold, 'io', (-.06, -.02, 0)), (LET, LET + 6, opn, 'out'), (LET + 8, LET + 30, hang('L')))
        flex = lambda f: aim_hand(vec(.40, .10, 1.10 + .02 * noise(f, 33, .6)), (-.12, 1, .10), (.45, .05, 1), curls(30 + 24 * pulse(f * .5), 40 + 30 * pulse(f * .5)))
        hr = phases(f, ready('R'), (6, 24, flex), (LET, LET + 26, hang('R')))
        monster_arm(F, 'L', hl, (-1.0, .05, 1.0)); monster_arm(F, 'R', hr, (1.0, .05, .8)); st['aL'] = F.arm['L']
        hands = None
        if max(am.values()) > 0: hg = spec(F.arm['L'], doll); hands = {x: hg[x][:3] + (am[x],) for x in 'LR'}
        survivor(F, doll, hands, {x: 18 + 52 * am[x] for x in 'LR'}); feet(F)
        w = 1 - .10 * E(f, GR, 24) * (.7 + .3 * pulse(f)) * alive - .36 * sq if f <= LET else lerp(.64, .72, E(f, LET, LET + 10)); F.v['neck'] = F.v['neck'] @ Matrix.Diagonal((w, 1, w, 1))
        # ---- the face: mouth open for air that does not come, eyes out, tongue out
        if f < GR + 2: sc = scream(f, E(f, 1, 5))
        else:
            gasp = .5 + .5 * math.sin(f * .5 + noise(f, 77, 1)); m = (2.5 + 1.0 * E(f, GR, 34) + .7 * gasp * fight + .5 * jolt * alive) * (1 - .35 * limp); sc = {'VMouth': (.86 - .10 * gasp * fight, 1, m)}
            t = E(f, 54, 74); put(F, 'Tongue', H @ T4(vec(.004, -.070 - .016 * t, 1.622), rot(20 + 26 * t + 8 * limp, 0, noise(f, 71, 1.4) * 9 * fight + 7)), (.8, .8, .9)) if t > 0 else None
            if f > CRU: sc['VMouthBlood'] = (1, 1, E(f, CRU, CRU + 30, 'out'))
        k = E(f, 5, 40) + .35 * E(f, 90, CRU); a = 1 - .55 * E(f, CRU + 6, CRU + 30)
        sc |= {'VEye.' + x: (1 + .13 * k * a, 1 + .10 * k * a, 1 + .40 * k * a) for x in 'LR'}; sc |= {'VPupil.' + x: 1 - .28 * k * alive for x in 'LR'}; sc |= {'VBrow.L': (1, 1, 1.4), 'VBrow.R': (1, 1, 1.4)}
        hc = H @ HC; look = hc + vec(0, 0, -.13); look = look.lerp(hc.lerp(doll.p['P'], .4), E(f, LET, LET + 18))
        cam(F, f, look, pos=vec(0, .05 * E(f, 90, CRU) * (1 - E(f, CRU + 2, CRU + 20)), 0), shake=.13 * fight + .3 * E(f, CRU - 30, CRU) * alive, roll=2.5 * E(f, 80, CRU) * (1 - E(f, CRU, CRU + 14)), lag=.26)
        thud(doll, st, ev, f); fr.append(finish(F, sc))
    return fr, ev
