"""Bake the original boss and partner clips. Run with python tools/animation/boss.py.

Frames use choreography's model convention (+X actor left, +Y down, -Z forward).
An opponent facing this character sees the actor's right on screen left.
"""
import argparse
import json

import numpy as np

from choreography import DATA, chain, held_guard, limit, pose, ready, rot, sample_blade, vec


BOSS_BLADE = 26  # Model pixels from the guard. Keep in sync with DuelGeometry.BOSS_BLADE.
DURATIONS = dict(BOSS_LEFT=18, BOSS_RIGHT=17, LEAP_CUT=38, RED_THRUST=29, RED_SWEEP=30,
                 BOW_POWER=54, BOW_ROLL=24, ROLL_CUT=18, BOW_VOLLEY=39, FLURRY=82,
                 PIN=14, PINNED=19, STOMP=12, CRUSHED=16, HEAVY_BLOCK=16, LEAP_BLOCK=10)
STRIKES = dict(BOSS_LEFT=10, BOSS_RIGHT=9, LEAP_CUT=19, RED_THRUST=15, RED_SWEEP=16, ROLL_CUT=9)
FLURRY = (9, 17, 33, 40, 46, 50, 54, 58, 73)


def angles(q):
    return q.as_euler('xyz', degrees=True).round(4).tolist()


def pivot(frame, degrees):
    return dict(frame, root=angles(rot((0, degrees, 0)) * rot(frame['root'])))


def airborne(frame, right, left):
    """Lift the feet relative to hips. Entity movement owns the jump itself."""
    return dict(frame, rightLeg=[right[0], 0, 7], rightKnee=[right[1], 0, 0],
                leftLeg=[left[0], 0, -8], leftKnee=[left[1], 0, 0])


def reach(frame, side, target, pole):
    """Free wrist IK. Targets are in actor axes, relative to the shoulder midpoint."""
    chest = rot(frame['root']) * rot(frame['body'])
    origin = [5 if side == 'left' else -5, 0, 0]
    upper, lower = chain(limit(chest.inv().apply(target) - origin, 8.45),
                         chest.inv().apply(pole), 4, 4.5, -1)
    return dict(frame, **{side+'Arm': angles(upper), side+'Elbow': angles(lower)})


def foot(frame, side, target):
    """Lock one ankle to an actor-space mark while the torso shifts weight."""
    hips = rot(frame['root'])
    sign = 1 if side == 'left' else -1
    delta = hips.inv().apply(vec(target) - frame['offset']) - [sign*2, 0, 0]
    upper, lower = chain(limit(delta, 11.99), vec((.2*sign, -.5, -1)), 6, 6, 1)
    return dict(frame, **{side+'Leg': angles(upper), side+'Knee': angles(lower)})


# High shoulders held just long enough to indicate which way the cut will go.
high_l = pose((-7, 46, -9), (-.62, -2, -6.3), (-55, 110), (-.73, 1.79, 1.15), tilt=4)
draw_l = pose((2, 37, -6), (-1.28, .3, -6.4), (-47, 77), (-.5, 1.45, .4))
in_l = pose((11, 21, -4), (-1.08, .3, -6.61), (-30, 42), (-.35, 1.58, -.83))
cut_l = pose((17, -2, 1), (-.4, 2.42, -7.37), (2, -1), (.56, 2.03, -1.8))
out_l = pose((23, -24, 8), (.2, 3.85, -6.48), (22, -45), (.86, 2.33, -2))
end_l = pose((24, -40, 8), (.74, 5, -5.6), (25, -91), (.92, 2.76, -1.4))
high_r = pose((-5, -48, 7), (.08, -1.56, -6.18), (-59, -110), (.83, 1.74, 1), tilt=6)
draw_r = pose((4, -37, 5), (.2, -.25, -6.64), (-53, -70), (.51, 1.49, .44))
in_r = pose((10, -24, 4), (.26, -.26, -6.7), (-36, -37), (.35, 1.81, -.6))
cut_r = pose((18, 2, -1), (-.51, 2.46, -7.29), (2, 0), (-.08, 2, -1.55))
out_r = pose((23, 27, -7), (-.86, 3.88, -6.1), (23, 46), (-.8, 2.32, -1.8))
end_r = pose((20, 42, -7), (-1.34, 4.85, -5.73), (24, 93), (-1, 2.73, -1.3))

side_r = pose((9, -49, 4), (.74, 2.97, -5.34), (-4, -121), (1.15, 2.43, .85))
flat_in = pose((14, -24, 3), (.5, 3.53, -6.43), (-6, -49), (.53, 2.34, -.35))
flat = pose((15, 2, -2), (-.5, 3.1, -7.23), (-4, 0), (.55, 2.15, -1.34))
flat_out = pose((13, 29, -6), (-.97, 2.68, -6.49), (-3, 52), (-.8, 2.04, -1.1))
side_l = pose((10, 46, -5), (-1.6, 2.49, -5.42), (1, 116), (-1.2, 2.3, -.03))
rest = pose((13, 18, -4), (-1.32, 5.6, -5.17), (-1, 27), (.14, 1.95, .58))

# Jump launch, free arm opening for balance, catch at the apex, and heavy landing.
crouch = pose((28, 23, -6), (-1.6, 4, -5.26), (13, 42), (-.7, 4.1, .6), 1.25, 4)
open_arm = reach(draw_l, 'left', (6.5, 1, -8.1), (1, .6, 0))
open_arm = airborne(open_arm, (14, 44), (-70, 87))
crest = pose((-13, 23, -10), (-.92, -3.22, -5.9), (-66, 141), (-.25, 1.1, 1.14), tilt=9)
crest = airborne(reach(crest, 'left', (5.7, 2.6, -9.2), (1, .9, .5)), (6, 73), (-88, 92))
crown = pose((-14, 3, -1), (-.34, -3.54, -6.2), (-71, 179), (0, 1.57, .82), tilt=12)
gather = airborne(crown, (-15, 79), (-72, 88))
drop = airborne(pose((2, 2, 0), (-.27, -2.45, -6.75), (-83, 6), (0, 1.2, -.36), tilt=13),
                (-8, 45), (-44, 40))
down = pose((19, 1, 0), (-.6, -.63, -7.13), (-47, 0), (0, 1.77, -1.63), tilt=8)
hammer = pose((30, 0, 0), (-.33, .59, -7.36), (1, 0), (.34, 2.66, -1.95), tilt=11)
land = pose((41, -3, 1), (-.45, 2.06, -7), (19, -2), (.34, 4.67, -1.2), tilt=15)
sink = pose((43, -3, 2), (-.54, 2.78, -6.85), (17, -2), (.34, 5.1, -.97), tilt=26)
lever = pose((31, -3, 2), (-.59, 3.76, -6.7), (16, -3), (.26, 3.6, -.66), tilt=8)
roll_ready = pose((26, -26, 9), (.29, 4, -6.1), (8, -57), (.74, 3.58, -.38), tilt=7)

brace = pose((8, 32, -6), (-1.24, 1.19, -6.52), (1, -7), (-.12, 2.33, 1.02))
point = pose((11, 45, -9), (-1.45, 1.55, -5.62), (0, -17), (-.73, 2.78, 1.67), tilt=1)
thrust_in = pose((14, 18, -4), (-1.2, 1.85, -6.38), (-2, -7), (.2, 2.14, -.94))
thrust = pose((21, 1, 1), (-.62, 1.5, -7.32), (-3, 0), (.64, 2.46, -2.68), 1.2, 3)
press = pose((25, -2, 2), (-.37, 1.15, -7.26), (-3, 0), (.39, 2.7, -3.29), 1.23, 4)
retire = pose((16, 17, -3), (-1.37, 2.6, -6.39), (3, 9), (.06, 2.37, -.65))

coil = pose((25, 54, -9), (-1.35, 4.16, -4.96), (8, 116), (-1.46, 3.93, .68), 1.26, 4)
low_l = pose((27, 31, -6), (-.67, 5.51, -5.38), (6, 58), (-.99, 3.93, -.62), 1.16, 6)
low = pose((29, 0, 0), (-.42, 5.27, -6.33), (6, 0), (.41, 3.86, -1.31), 1.19, 5)
low_r = pose((27, -31, 6), (.31, 5.48, -5.28), (7, -61), (1, 3.69, -.76), 1.16, 6)
turn = pose((23, -51, 9), (.83, 4.79, -4.89), (5, -113), (1.24, 3.2, .34), 1.22, 4)

CLIPS = {
    'BOSS_LEFT': [(0, ready), (2.7, draw_l), (5.5, high_l), (7.5, draw_l), (9, in_l),
                  (10, cut_l), (11, out_l), (12.8, end_l), (15, roll_ready), (18, ready)],
    'BOSS_RIGHT': [(0, ready), (3.6, side_r), (5.8, turn), (7, side_r), (8, flat_in),
                   (9, flat), (10, flat_out), (11.8, side_l), (14.6, rest), (17, ready)],
    'LEAP_CUT': [(0, ready), (3, crouch), (5, draw_l), (7, open_arm), (10, crest),
                 (13, gather), (15.2, gather), (17, drop), (18, down), (19, hammer),
                 (20.2, land), (22, sink), (24, land), (27, sink), (31.5, lever),
                 (35, rest), (38, ready)],
    'RED_THRUST': [(0, ready), (4, brace), (7.8, point), (10, brace), (12.8, point),
                   (14, thrust_in), (15, thrust), (16.1, press), (18.5, thrust),
                   (21, retire), (24, rest), (29, ready)],
    'RED_SWEEP': [(0, ready), (3.4, side_l), (7, coil), (9, low_l), (10, coil),
                  (11.4, pivot(coil, -60)), (12.6, pivot(coil, -145)),
                  (13.6, pivot(coil, -239)), (14.4, pivot(coil, -313)),
                  (15, low_l), (16, low), (17, low_r), (18.6, turn), (21, roll_ready),
                  (25, rest), (30, ready)],
    'ROLL_CUT': [(0, roll_ready), (3, draw_r), (5.2, high_r), (7, draw_r), (8, in_r),
                 (9, cut_r), (10, out_r), (12, end_r), (15, rest), (18, ready)],
}

# Alternate shoulders, then narrow both arcs for the quick four. The final
# vertical accent has its own long lift and a distinct recovery.
CLIPS['FLURRY'] = [
    (0, ready), (3, draw_l), (5.5, high_l), (8, in_l), (9, cut_l), (10, out_l),
    (12, side_r), (14, high_r), (16, in_r), (17, cut_r), (18, out_r), (20, end_r),
    (24, rest), (27.6, side_l), (30.5, high_l), (32, in_l), (33, cut_l), (34, out_l),
    (36.4, side_r), (39, flat_in), (40, flat), (41, flat_out), (43, side_l),
    (45, flat_out), (46, flat), (47, flat_in), (48, draw_r), (49, in_r), (50, cut_r),
    (51, out_r), (52, side_l), (53, flat_out), (54, flat), (55, flat_in),
    (56, side_r), (57, flat_in), (58, flat), (59, flat_out), (61, side_l),
    (64, draw_l), (67.5, crown), (70, crown), (72, down), (73, hammer),
    (74.3, land), (76.5, lever), (79, rest), (82, ready)]


def bow(draw, height=0, rise=0, lean=0):
    """Draw changes shoulder yaw as well as the distance between the wrists.

    The client anchors the bow at the left hand and follows the right hand
    with the centre of the string until release. Draw > 1 is the follow-through.
    """
    d = min(draw, 1)
    recoil = max(0, draw-1) * 4
    yaw = 14 + 48*d + 3*recoil
    torso = (5 - 7*d + lean, yaw, -3*d)
    center = (-.1-.42*d, 2.5-.98*d+rise, .45*d)
    frame = pose(torso, (-1, 2, -5), (0, 0), center)
    y = height + .86 - d*1.82
    frame = reach(frame, 'left', (-.4-.7*d, y, -7.32-4.36*d+.75*recoil), (1, .5, 0))
    frame = reach(frame, 'right', (-1.57-.44*d-1.32*recoil, y-.08-.5*recoil,
                                  -5.91+5.1*d+2.72*recoil), (-1, .33, .8))
    return dict(frame, head=angles(rot(torso).inv()*rot((height*2.2+3, 3, -3))))


take = reach(rest, 'left', (7, -1, 1), (1, 1, 0))
nock = bow(.05, 1.93)
level = bow(.39, .26)
aim = bow(.93)
tension = bow(1, -.08, .06)
snap = bow(1.25, -.22, .08, -2)
loose = bow(.84, .95, .45)
step_back = foot(take, 'right', (-4.6, 9.1, 3.95))
advance = foot(nock, 'left', (3.3, 9.6, -4.2))
CLIPS['BOW_POWER'] = [
    (0, ready), (2, rest), (4.5, step_back), (6.7, take), (9, advance), (11, nock),
    (14, level), (18, bow(.68, -.32)), (23, aim), (27, tension), (29, bow(1, -.16)),
    (30.3, snap), (32, bow(1.1, -.16)), (35, loose), (38, bow(.54, 1.64)),
    (42, nock), (46, take), (49, rest), (54, ready)]


def flying_bow(tick, draw, y):
    t = (tick - 8)/27
    frame = bow(draw, y, -.08, 4 - 6*t)
    lift = np.sin(t*np.pi)
    return airborne(frame, (5-34*t, 22+62*lift), (-35-46*lift+11*t, 38+45*lift))


CLIPS['BOW_VOLLEY'] = [
    (0, ready), (3.8, take), (6, bow(.05, 2.74, 1.84, 16)), (8, level),
    *[(t, flying_bow(t, d, y)) for t, d, y in (
        (11, .69, .38), (14, .95, .29), (14.7, 1.17, .11), (15.9, .24, 1.33),
        (18, .95, .64), (18.7, 1.17, .42), (19.9, .24, 1.53),
        (22, .95, .65), (22.7, 1.18, .49), (24.5, .11, 1.82), (27.3, .7, .36),
        (30, .97, .14), (31, 1, .18), (31.8, 1.25, -.08), (33.6, .55, 1.3))],
    (35, bow(.1, 2.33, 1.63, 16)), (36.8, take), (39, ready)]


def tumble(turn):
    """Forward roll around the hips. Keep the shoulders, folded legs and
    eight-pixel head above the ground as the contact point changes."""
    root = rot((turn, 0, 0))
    spine = rot((48, 0, -6))
    head = rot((27, 0, 0))
    frame = airborne(crouch, (-115, 140), (-126, 130))
    frame.update(root=angles(root), body=angles(spine), head=angles(head),
                 rightArm=[-84, 12, 17], rightElbow=[-105, 0, 0],
                 leftArm=[-78, -12, -18], leftElbow=[-96, 0, 0])
    chest = root * spine
    neck = chest.apply([0, -12, 0])
    corners = vec([[x, y, z] for x in (-4.6, 4.6) for y in (-9.6, 0) for z in (-4.6, 4.6)]
                  + [[0, -12.4, 0]])
    floor = max(3, max((neck + (chest*head).apply(corners))[:, 1]))
    for side in ('left', 'right'):
        thigh = root * rot(frame[side+'Leg'])
        knee = thigh.apply([0, 6, 0])
        end = knee + (thigh*rot(frame[side+'Knee'])).apply([0, 6, 0])
        floor = max(floor, knee[1]+2, end[1]+1)
    frame['offset'] = [0, round(12-floor, 4), 0]
    return frame


def tumbling_keys():
    # Densify the floor constraint where the head changes contact corners.
    path = [(16.25, 27), (17.2, 68), (18, 102), (18.7, 134), (19.35, 171),
            (20, 216), (20.8, 264), (21.6, 310), (22.1, 341)]
    for (t0, a), (t1, b) in zip(path, path[1:]):
        for u in (0, .25, .5, .75):
            yield t0 + (t1-t0)*u, tumble(a+(b-a)*u)
    yield path[-1][0], tumble(path[-1][1])


CLIPS['BOW_ROLL'] = [
    (0, ready), (2.4, take), (4, nock), (6, level), (10.2, aim), (12, tension),
    (12.8, snap), (14.1, bow(.31, 2, .54, 9)), (15.4, crouch),
    *tumbling_keys(),
    (22.9, crouch), (24, roll_ready)]


# Partner reactions. The pin contact is intentionally in front of the player
# and low enough for the descending blade to pass under the raised shoe.
stamp_up = foot(rest, 'right', (-2.2, 5, -5.9))
stamp = foot(pose((13, 9, -2), (-.64, 3, -6.8), (-12, -17), (.66, 2.42, -1.19)),
             'right', (-1.08, 9.18, -6.67))
weight = foot(pose((22, 12, -4), (-.75, 3.49, -6.74), (-6, -24), (.56, 3.33, -2)),
              'right', (-1.08, 9.18, -6.67))
jam = pose((62, 0, 0), (-.54, 5.1, -4.86), (8.5, 0), (.87, 7.22, .76), tilt=34)
resist = pose((58, 0, 0), (-.5, 4.36, -5.21), (8.7, 0), (.87, 7.28, .83), tilt=18)
stumble = pose((-13, 8, 4), (-1.45, 5.3, -5.4), (12, 15), (-.46, 2.85, 1.93), tilt=-18)
stomp_down = airborne(rest, (-9, 12), (-72, 91))
rebound = airborne(draw_r, (-63, 85), (-91, 103))
duck = pose((48, -27, 5), (.37, 4, -5.76), (12, -64), (.7, 5.27, -1.26), tilt=42)
crushed = pose((56, -26, 8), (.61, 4.55, -5.36), (9, -89), (.78, 6.36, -1.18), tilt=59)
shove = pose((-14, 5, 7), (-.21, .66, -6.35), (-16, 68), (-1.17, 3.62, 2.34), tilt=-21)
absorb = pose((3, -4, 3), (-.35, 2.44, -6.7), (-2, 78), (.69, 4.62, 1.14), tilt=7)
CLIPS.update(
    PIN=[(0, ready), (1.5, stamp_up), (3, stamp), (4.6, weight), (7, stamp),
         (8.9, weight), (11.4, stamp_up), (14, ready)],
    PINNED=[(0, thrust), (1.4, lever), (3, jam), (5.7, resist), (8, jam), (10, resist),
            (11.3, lever), (13, stumble), (15, foot(rest, 'right', (-4, 8.5, 4))), (19, ready)],
    STOMP=[(0, airborne(rest, (-66, 89), (-49, 65))), (1.3, stomp_down),
           (2, airborne(rest, (-4, 7), (-79, 100))), (4, rebound),
           (6.7, airborne(rest, (-27, 59), (-52, 74))), (10, crouch), (12, ready)],
    CRUSHED=[(0, low_r), (1.4, duck), (2.5, crushed), (4, duck), (6.7, crushed),
             (10, lever), (13, rest), (16, ready)],
    LEAP_BLOCK=[(0, held_guard), (1, shove), (2.4, foot(shove, 'right', (-4, 8.4, 5))),
                (4, absorb), (5.6, foot(absorb, 'left', (3.8, 8.93, -1.4))), (7.5, rest), (10, ready)],
    HEAVY_BLOCK=[(0, held_guard), (1.7, shove), (3.7, foot(shove, 'right', (-4, 8.4, 5))),
                 (5.4, absorb), (7.4, foot(absorb, 'left', (3.8, 8.93, -1.4))),
                 (9, absorb), (12.5, rest), (16, ready)])


def sample(keys, times):
    return sample_blade(keys, times, BOSS_BLADE)


def validate(arcs):
    # Arc coordinates are right/up/forward. A positive right coordinate
    # appears on screen left when looking at this actor from the front.
    assert len(arcs) == len(STRIKES) + len(FLURRY)
    for name, trace in arcs.items():
        begin, hit, end = np.array(trace)[[0, 4, 8], 3:]
        assert abs(hit[0]) < .1 and hit[2] > 2.1, name
        assert all(row[4] > 0 for row in trace), name
        if name in ('BOSS_LEFT', 'RED_SWEEP', 'FLURRY_0', 'FLURRY_2', 'FLURRY_4', 'FLURRY_6'):
            assert begin[0] > 0 > end[0], name
        elif name in ('BOSS_RIGHT', 'ROLL_CUT', 'FLURRY_1', 'FLURRY_3', 'FLURRY_5', 'FLURRY_7'):
            assert begin[0] < 0 < end[0], name
        elif name == 'RED_THRUST':
            assert begin[2] < hit[2] < end[2]
        if name in ('BOSS_LEFT', 'LEAP_CUT', 'ROLL_CUT', 'FLURRY_8'):
            assert begin[1] > 1.5 > hit[1] > end[1] > 0, name
        if name == 'RED_SWEEP':
            assert all(0 < row[4] < .6 for row in trace)


def bake(arcs_only=False):
    assert DURATIONS.keys() == CLIPS.keys()
    if arcs_only:
        motions = json.loads(DATA.with_name('boss_motions.json').read_text())
    else:
        motions = {name: [dict(t=round(t/duration, 6), **key) for t, key in CLIPS[name]]
                   for name, duration in DURATIONS.items()}
    assert DURATIONS.keys() == motions.keys()
    arcs = {}
    for name, duration in DURATIONS.items():
        track = motions[name]
        assert track[0]['t'] == 0 and track[-1]['t'] == 1
        assert all(a['t'] < b['t'] for a, b in zip(track, track[1:]))
        assert all(key.keys() == ready.keys() | {'t'} for key in track)
        assert all(len(key[joint]) == 3 for key in track for joint in ready)
        if name not in STRIKES and name != 'FLURRY':
            continue
        for i, tick in enumerate(FLURRY if name == 'FLURRY' else [STRIKES[name]]):
            trace = sample(track, (np.arange(-4, 5)/4 + tick) / duration)
            arcs[name if name != 'FLURRY' else f'FLURRY_{i}'] = trace.round(5).tolist()
    validate(arcs)
    output = {'boss_arcs.json': arcs}
    if not arcs_only:
        output['boss_motions.json'] = motions
    for file, dataset in output.items():
        content = json.dumps(dataset, separators=(',', ':'), allow_nan=False)
        DATA.with_name(file).write_text(content.replace('},{', '},\n{').replace(']],', ']],\n')+'\n')
    print(f'Baked {len(arcs)} contact windows from {len(motions)} tracks.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--arcs-only', action='store_true', help='Only rebuild contact paths from boss_motions.json.')
    bake(parser.parse_args().arcs_only)
