# Be The Monster kill animations

Made with Blender's Python module (`pip install bpy`, Blender 5.3).

1. `python build.py`: builds the survivor, the monster's arms and legs, and the kill camera (`kills_base.blend`).
2. `python anim.py rec <kill>` for each of `spine twist eyes stomp`, then `python anim.py bake`: records the kills and puts them on the timeline (`kills.blend`, `kills.json` with the timing of sounds and blood). `engine.py` holds what they share: the survivor's ragdoll, arm and leg solving, grips that lie on the skull's surface, and the spine's physics.
3. `python export.py`: writes `kills.glb`.
4. To check: `python audit.py <kill>` measures every frame (bent wrists, hands inside things, bodies under the floor, sudden jumps), and `python dense.py <kill> <step> <from> <to> <view>` renders a strip of frames (views: cam, side, left, close, closeL, wide, back).

`kills.glb` is embedded in `index.html` (base64, `data-vfs="kills.glb"`), and the contents of `kills.json` are the `KINFO` constant there.
The scripts write to a fixed working folder, set at the top of each.

## The four newer kills

Jaw Ripper, Heart Rip, Torn in Half and The Feast live in `anim2.py` (run by `anim.py`), and their extra parts (jaw, heart, guts, split body, teeth, wounds) in `more.py` (run by `build.py`).

After `export.py`:

- `slim.py` drops keyframes that carry no motion, so kills.glb goes from about 10 MB to under 5 MB.
- `foot.py` measures the floor each kill needs; the game uses it to turn the kill away from walls.

`hands.py` and `touch.py` are close-up checks of the hands.

## Throat Crush

`anim3.py` (run by `anim.py`, name `choke`). Its two recorded sounds, `sfx/choke.mp3` and `sfx/neckcrush.mp3`, are cut from CC0 (public domain) recordings on freesound.org: 194720 "Guy choking" (pfranzen), 826999 "Gurgling-Choking" (JadeW40), 134025 "Necksnap_build" (danielrutterfilms) and 355052 "Bone Crunch" (GreatNate98).

## The people

The nine survivors and their walking, running, crouching and waiting come from the Microsoft Rocketbox Avatar Library (https://github.com/microsoft/Microsoft-Rocketbox), MIT license, copyright (c) 2020 Microsoft: see `people/LICENSE.txt`.

- `people/conv.py <n> <Name>` (list in `cast.txt`) refits one person onto the skeleton the kills are animated on, cuts the mesh at the waist, neck and jaw, bakes the faces and writes `<n>.bin`.
- `people/lod.mjs` adds a lighter mesh for people far away (needs `meshoptimizer`).
- `people/anims.py` writes the motion file `people_anims.json`.

`engine.py` and `more.py` read person 1 (`1.npz`, written by `conv.py`), so the claws touch a real body.
