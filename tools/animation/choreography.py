"""Author the duel in model pixels and export quaternions as XYZ Euler degrees.

Run with Python and NumPy/SciPy. The Blender stage reads the *same* clip data as
the game. +X is the actor's left, +Y is down, -Z is forward, origin at hips.
"""
import json
import math
import argparse
from pathlib import Path

import numpy as np
from scipy.spatial.transform import Rotation, Slerp


ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'src/main/resources/assets/sekiromc/motions.json'
BLADE = 24  # Model pixels from the guard. Keep in sync with DuelGeometry.BLADE.
TICKS = dict(IDLE=44, SLASH_1=10, SLASH_2=10, SLASH_3=12, GUARD=4,
             DEFLECT=7, DEFLECT_LEFT=7, STAGGER=32, FINISHER=32, BLOCK=6,
             DIAGONAL=22, SWEEP=18, DODGE=8, COUNTER=9, GUARD_CUT=9,
             THRUST=9, CHARGE=10, DASH_CUT=11, HIT=6)
IMPACT = dict(SLASH_1=5, SLASH_2=5, SLASH_3=6, FINISHER=8, DIAGONAL=14,
              SWEEP=10, COUNTER=4, GUARD_CUT=4, THRUST=3, DASH_CUT=5)


def vec(v):
    return np.array(v, dtype=float)


def rot(angles):
    return Rotation.from_euler('xyz', angles, degrees=True)


def unit(v):
    return v / np.linalg.norm(v)


def limit(v, distance):
    return v if np.linalg.norm(v) < distance else unit(v) * distance


def chain(target, pole, length, end_length, bend):
    """Solve a two-bone joint whose hinge is its local X axis."""
    direction = unit(target)
    d = np.linalg.norm(target)
    mid = (length ** 2 + d ** 2 - end_length ** 2) / (2 * d)
    toward = unit(pole - direction * (direction @ pole))
    elbow = direction * mid + toward * math.sqrt(max(0, length ** 2 - mid ** 2))
    y = unit(elbow)
    hand = unit(target - elbow)
    z = unit(hand - y * (y @ hand)) * bend
    x = np.cross(y, z)
    upper = Rotation.from_matrix(np.column_stack([x, y, z]))
    hinge = bend * math.degrees(math.acos(np.clip(y @ hand, -1, 1)))
    return upper, rot((hinge, 0, 0))


def pose(torso, wrist, sword, centre=(0, 1.45, 0), stance=1, tilt=0):
    """Two-handed grip. Project the handle into both reach spheres before IK.

    The two grip targets stay 2.9 pixels apart. Blade pitch/yaw are in actor
    space. A wrist target is relative to the chest at shoulder height.
    """
    pitch, yaw, roll = torso
    hips = rot((0, yaw * .25, 0))
    chest = rot(torso)
    blade = rot((*sword, 0)) if len(sword) == 2 else rot(sword)
    offset = vec(centre)
    parts = dict(root=hips, body=hips.inv() * chest,
                 head=chest.inv() * rot((tilt, yaw * .26, roll * .37)))

    r, l = vec((-5, 0, 0)), vec((5, 0, 0))
    grip = (chest.inv() * blade).apply([0, 0, 2.9])
    joint = vec(wrist)
    for _ in range(20):
        joint = l - grip + limit(joint + grip - l, 8.36)
        joint = r + limit(joint - r, 8.36)
    assert np.linalg.norm(joint + grip - l) < 8.49, (torso, wrist, sword)
    for side, sign, origin, target in [('right', -1, r, joint), ('left', 1, l, joint + grip)]:
        arm, elbow = chain(target - origin, vec((sign * .87, 1.2, .55)), 4, 4.5, -1)
        parts[side + 'Arm'] = arm
        parts[side + 'Elbow'] = elbow
        if sign < 0:
            parts['blade'] = (chest * arm * elbow).inv() * blade
        hip = vec((sign * 2, 0, 0))
        ankle = vec((sign * (3 + stance * .55), 12, -sign * stance * 2.85))
        leg = limit(hips.inv().apply(ankle - offset) - hip, 11.97)
        thigh, knee = chain(leg, vec((sign * .35, 0, -1)), 6, 6, 1)
        parts[side + 'Leg'] = thigh
        parts[side + 'Knee'] = knee
    values = {k: v.as_euler('xyz', degrees=True) for k, v in parts.items()}
    values['offset'] = offset
    return {k: v.round(4).tolist() for k, v in values.items()}


# Distinct weight shifts, small overshoots and stepping distances are intentional.
# Each strike crosses the centreline at the designated contact tick.
# Turn the longer blades out of the opposite head's space throughout the idle cycle.
ready = pose((9, 9, -2), (-1.15, 5.25, -5.6), (-32, -31), (.1, 1.45, 0))
breath = pose((7, 10, -1), (-1.1, 4.9, -5.7), (-35, -30), (.1, 1.24, 0), tilt=-2)
settle = pose((10, 8, -2), (-1.17, 5.45, -5.45), (-30, -32), (.08, 1.58, 0))
guard = pose((13, 15, -6), (-1.6, 2, -6.1), (-26, -69), (.2, 1.87, 0), tilt=4)
# Keep the hilt well ahead of the chest. The blade points across toward the
# near side of the shoulder camera and reads horizontally from behind as well.
held_guard = pose((14, 3, -3), (.4, .35, -7.15), (-5, 57), (.25, 1.87, 0), tilt=3)
impact_r = pose((7, 31, -12), (-2.9, .8, -6.3), (-54, -28), (-.5, 2, .55), tilt=-4)
impact_l = pose((10, -28, 11), (1, .7, -6.2), (-59, 26), (.4, 2.1, .5), tilt=-2)
recoil_r = pose((3, 32, -10), (-2, -.3, -6.7), (-60, -22), (-.9, 2.45, .9), tilt=-6)
recoil_l = pose((4, -37, 15), (1.7, -.3, -5), (-66, 15), (.8, 2.35, .9), tilt=-7)
block = pose((6, 9, -7), (.3, .7, -6.38), (-8, 63), (0, 2.35, .83), tilt=-4)

# Right high preparation, descending contact, low left follow-through.
lift = pose((5, 22, -7), (-1.35, 1.1, -5.5), (-60, 13), (-.2, 1.27, .32))
raised = pose((-3, 35, -5), (-.6, -2.3, -6.45), (-68, 86), (-.8, 1.15, .72), tilt=3)
wind = pose((-4, 41, -6), (-.85, -2.5, -6.3), (-64, 101), (-.95, 1.46, .94), tilt=4)
release = pose((3, 25, -6), (-1.4, -1.9, -6.5), (-41, 42), (-.42, 1.25, -.14))
cut = pose((17, -5, 1), (-.65, 3.05, -7.6), (3, -3), (.48, 1.8, -1.34))
carry = pose((25, -30, 12), (1.65, 4.7, -5), (27, -57), (.93, 2.52, -1.81), tilt=6)
left_low = pose((21, -37, 12), (1.45, 4.85, -4.3), (23, -77), (.75, 2.55, -1.1), tilt=6)
recover = pose((14, -10, 4), (.45, 5.2, -5.25), (5, -35), (.45, 1.83, -.34))

# A waist-height sweep. The initial recovery also accepts a cut from above.
left = pose((13, -40, 6), (1, 3.3, -4.8), (-6, -94), (.6, 2.2, .6))
coil = pose((17, -51, 8), (1.2, 3, -4.55), (1, -125), (1.06, 2.82, .72))
sweep_in = pose((15, -29, 6), (1.35, 3.35, -6.3), (1, -64), (.46, 2.34, -.19))
sweep = pose((14, 3, -1), (-.15, 3.6, -7.3), (-2, 1), (-.26, 2.1, -1.32))
sweep_out = pose((13, 36, -7), (-1.8, 3.25, -5.7), (-6, 70), (-.97, 2.32, -1.26))
right = pose((14, 45, -9), (-1.65, 3.65, -4.8), (-8, 99), (-.84, 2.31, -.63))
gather = pose((10, 18, -6), (-1.45, 4.6, -5), (-14, 38), (-.3, 1.62, -.1))

high = pose((-5, 15, 1), (-.6, -2.3, -6.4), (-89, 0), (0, 1.25, .55), tilt=4)
fall = pose((7, 2, 2), (-.4, -1.9, -6.5), (-55, 0), (.3, 1.51, -.38))
cleave = pose((33, -4, 1), (.35, 4, -5.95), (36, -5), (.4, 3.1, -1.9), 1.23, 12)
low = pose((28, -6, 3), (.25, 4.5, -5.6), (27, -9), (.4, 2.7, -1.16), tilt=8)
prepare = pose((10, 16, -2), (-1.4, 4.4, -5.24), (-29, -20), (.04, 1.55, .12))
draw = pose((12, 25, -2), (-1.85, 3.35, -4.51), (-14, -15), (-.55, 2.03, .62))
charge = pose((16, 37, -3), (-2.4, 3, -3.55), (1, -12), (-.93, 2.7, 1.2), tilt=-2)
aim = pose((12, 28, -3), (-1.95, 2.5, -4.4), (-2, -8), (-.75, 2.06, .7))
thrust = pose((22, -6, 2), (.25, 2.6, -8.1), (-4, -3), (.41, 2.36, -2), 1.25)
dash = pose((28, 21, -8), (-1.55, 4.2, -5.15), (9, 53), (-.8, 2.75, -1.8), 1.38)
skid = pose((35, 19, -11), (-1.32, 3.6, -4.6), (-9, 66), (-.57, 3.54, -1.95), -.9)
rise = pose((7, 21, -10), (-1.1, -.5, -6), (-46, 44), (-.5, 1.25, -.64))
flinch = pose((-20, -24, 11), (.6, 4.7, -3.6), (-38, -70), (.6, 2.25, 1.35), tilt=-27)
collapse = pose((40, -21, 14), (.8, 5.8, -3.7), (12, -85), (.65, 4.4, -.3), 1.1, 39)
kneel = pose((47, -26, 16), (1, 5.8, -3.9), (9, -87), (.87, 5.1, -.39), 1.1, 49)


def lifted_foot(frame, ankle):
    """Plant the left foot, solve the right leg against an actor-space target."""
    hips = rot(frame['root'])
    target = hips.inv().apply(vec(ankle) - frame['offset']) - [-2, 0, 0]
    assert 0 < np.linalg.norm(target) < 12
    upper, lower = chain(target, vec((-.22, -1, -1)), 6, 6, 1)
    return dict(frame, rightLeg=upper.as_euler('xyz', degrees=True).round(4).tolist(),
                rightKnee=lower.as_euler('xyz', degrees=True).round(4).tolist())


# Pull the silhouette back during the camera move. Contact and the second
# weight shift are separate beats, both with planted feet and a fixed grip.
close_in = pose((8, 39, -3), (.45, 2.95, -6.55), (-9, 18), (-.35, 1.97, .95))
wind_back = pose((-10, 63, -5), (.92, 1.9, -5.49), (-3, 6), (-.7, 2.34, 2.58), tilt=2)
draw_back = pose((-13, 71, -5), (1.1, 1.65, -5.41), (-2, 4), (-.9, 2.41, 2.94), tilt=3)
drive = pose((-3, 36, -3), (.2, 1.48, -6.42), (-2, 1), (-.34, 1.92, 1.59))
contact = pose((1, 0, 0), (-.68, 1.62, -6.92), (-3.5, 0), (.65, 1.8, 1.2))
catch = pose((4, 0, 1), (-.67, 1.03, -6.94), (-3.5, 0), (.55, 1.95, .73), tilt=2)
brace = pose((3, 0, 1), (-.67, 1.19, -6.94), (-3.5, 0), (.55, 1.95, .91), tilt=1)
press = pose((6, 0, 1), (-.67, .74, -6.9), (-3.5, 0), (.55, 2.02, .35), tilt=1.5)
follow = pose((16, 0, 1), (-.64, -1.32, -6.78), (-4.2, 0), (.45, 2.4, -1.66), tilt=4)
balance = pose((16, 0, 1), (-.61, -1.32, -6.78), (-4.2, 0), (.45, 2.41, -1.81), tilt=3)
step_up = lifted_foot(pose((9, 1, 3), (-.75, .17, -6.86), (-3, 0), (.8, 1.75, -2.5)),
                      (-3.1, 8.3, -.5))
chamber = lifted_foot(pose((-1, 2, 4), (-.8, 1.74, -6.8), (-2, 0), (.8, 1.4, -3.6)),
                      (-2.2, 4.2, -6.6))
push = lifted_foot(pose((-11, 4, 3), (-.6, 2.77, -6.5), (0, 0), (.55, 1.14, -4.6)),
                   (-1, -3.35, -15.35))
release_grip = lifted_foot(pose((-14, 22, 1), (-1.44, 2.7, -5.5), (2, -6), (.55, 1.5, -4.03)),
                           (-1.1, -2.8, -14.88))
spring = lifted_foot(pose((-9, 34, -3), (-2.2, 2.9, -4.85), (6, 4), (.45, 1.68, -2.45)),
                     (-2.5, 4.7, -6.8))
pull_clear = lifted_foot(pose((1, 40, -5), (-2.3, 3.5, -4.6), (12, 37), (-.52, 2, .15)),
                         (-3.3, 9.3, .8))
land = pose((15, 30, -6), (-1.5, 4.9, -5.3), (7, 54), (-.67, 2.72, .6))

CLIPS = {
    'IDLE': [(0, ready), (14, breath), (24, ready), (34, settle), (44, ready)],
    'SLASH_1': [(0, ready), (1, prepare), (2, lift), (3, raised), (4, release), (5, cut), (6.3, carry), (8, recover), (10, ready)],
    'SLASH_2': [(0, recover), (2, left), (3.4, coil), (4.15, sweep_in), (5, sweep), (6, sweep_out), (7.5, right), (10, ready)],
    'SLASH_3': [(0, gather), (2, lift), (4, high), (5, fall), (6, cut), (7.5, cleave), (9, low), (12, ready)],
    'GUARD': [(0, ready), (1.65, held_guard), (4, held_guard)],
    'DEFLECT': [(0, guard), (.75, impact_r), (1.8, recoil_r), (3, impact_r), (7, guard)],
    'DEFLECT_LEFT': [(0, guard), (.75, impact_l), (1.8, recoil_l), (3, impact_l), (7, guard)],
    'BLOCK': [(0, held_guard), (.9, block), (2, block), (4.5, held_guard), (6, held_guard)],
    'STAGGER': [(0, ready), (2.5, flinch), (6.5, collapse), (10, kneel), (15, collapse), (22, kneel), (27, collapse), (32, ready)],
    'HIT': [(0, ready), (1.45, flinch), (2.8, flinch), (6, ready)],
    'DIAGONAL': [(0, ready), (4, lift), (8.2, raised), (11.5, wind), (12.2, raised), (13, release), (14, cut), (15.35, carry), (17.2, left_low), (19.9, recover), (22, ready)],
    'SWEEP': [(0, ready), (2, recover), (4.7, left), (7.8, coil), (8.6, left), (9.15, sweep_in), (10, sweep), (11, sweep_out), (12.5, right), (15.7, gather), (18, ready)],
    'FINISHER': [(0, ready), (2, close_in), (4.4, wind_back), (6, draw_back), (7, drive),
                 (8, contact), (9.25, catch), (11, brace), (12, press), (14, follow),
                 (15, balance), (16.6, step_up), (17.85, chamber), (19, push),
                 (20.1, release_grip), (21.8, spring), (23, pull_clear),
                 (24.5, land), (28.5, gather), (32, ready)],
    'DODGE': [(0, ready), (1, dash), (3, skid), (5.1, dash), (8, ready)],
    'COUNTER': [(0, guard), (1, lift), (2, raised), (3, release), (4, cut), (5.1, carry), (6.5, left_low), (9, ready)],
    'GUARD_CUT': [(0, ready), (1, prepare), (2.6, left_low), (4, sweep), (5.7, rise), (7, lift), (9, ready)],
    'CHARGE': [(0, ready), (1, prepare), (5.5, draw), (10, charge)],
    'THRUST': [(0, charge), (1, aim), (3, thrust), (4, thrust), (6, aim), (9, ready)],
    'DASH_CUT': [(0, dash), (2, right), (3.8, sweep_out), (5, sweep), (6.4, sweep_in), (7.7, left), (9.6, recover), (11, ready)],
}


def sample_blade(frames, at, length):
    """Evaluate CombatRig in model space. Runtime entity scaling belongs to the server."""
    times = [frame['t'] for frame in frames]

    def track(key):
        poses = Rotation.from_euler('xyz', [f[key] for f in frames], degrees=True)
        return Slerp(times, poses)(at)

    offset = np.array([np.interp(at, times, [f['offset'][i] for f in frames])
                       for i in range(3)]).T
    body = track('root') * track('body')
    arm = body * track('rightArm')
    forearm = arm * track('rightElbow')
    blade = forearm * track('blade')
    hand = (offset + [0, -12, 0] + body.apply([-5, -10, 0])
            + arm.apply([0, 4, 0]) + forearm.apply([0, 4.5, 0]))
    guard = hand + blade.apply([0, 0, -2])
    tip = hand + blade.apply([0, 0, -2 - length])
    path = np.column_stack([guard, tip]) * (-.9375 / 16)
    assert np.allclose(np.linalg.norm(path[:, :3] - path[:, 3:], axis=1), length * .9375 / 16)
    return path


def arc(name, frames):
    at = (np.arange(-4, 5) / 4 + IMPACT[name]) / TICKS[name]
    return sample_blade(frames, at, BLADE).round(5).tolist()


def write_arcs(motions):
    arcs = {name: arc(name, motions[name]) for name in IMPACT}
    for name, path in arcs.items():
        if name != 'FINISHER':
            assert path[4][5] > 2 and abs(path[4][3]) < .15, name
            assert all(row[4] > 0 for row in path), name
    assert arcs['DIAGONAL'][0][3] > 0 > arcs['DIAGONAL'][-1][3]
    assert arcs['DIAGONAL'][0][4] > arcs['DIAGONAL'][-1][4]
    assert arcs['SWEEP'][0][3] < 0 < arcs['SWEEP'][-1][3]
    DATA.with_name('arcs.json').write_text(json.dumps(arcs, separators=(',', ':')).replace(']],', ']],\n') + '\n')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--edited', type=Path, help='Bake the take exported from Blender instead of the authored poses.')
    mode.add_argument('--arcs-only', action='store_true', help='Only rebuild contact paths from motions.json.')
    args = parser.parse_args()
    if args.arcs_only or args.edited:
        motions = json.loads((args.edited or DATA).read_text())
    else:
        motions = {}
        for name, sequence in CLIPS.items():
            motions[name] = [dict(t=round(tick / TICKS[name], 6), **frame) for tick, frame in sequence]
    assert motions.keys() == TICKS.keys()
    for name, track in motions.items():
        assert track[0]['t'] == 0 and track[-1]['t'] == 1
        assert all(a['t'] < b['t'] for a, b in zip(track, track[1:]))
        for key in track:
            assert key.keys() == ready.keys() | {'t'}
            assert all(len(key[bone]) == 3 and np.isfinite(key[bone]).all() for bone in ready)
    DATA.parent.mkdir(exist_ok=True, parents=True)
    write_arcs(motions)
    if not args.arcs_only:
        DATA.write_text(json.dumps(motions, separators=(',', ':')).replace('},{', '},\n{') + '\n')
    print('Baked', len(IMPACT), 'contact windows from', len(motions), 'motions.')
