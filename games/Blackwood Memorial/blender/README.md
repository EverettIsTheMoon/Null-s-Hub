# Be The Monster kill animations

Made with Blender's Python module (`pip install bpy`, Blender 5.3).

1. `python build.py`: builds the survivor, the monster's arms and legs, and the kill camera (`kills_base.blend`).
2. `python anim.py`: animates the four kills, bakes them to keyframes (`kills.blend`, `kills.json` with the timing of sounds and blood).
3. `python export.py`: writes `kills.glb`.
4. `python look.py kills.blend out/prefix 30 60 --views=cam,side`: renders frames to check them.

`kills.glb` is embedded in `index.html` (base64, `data-vfs="kills.glb"`), and the contents of `kills.json` are the `KINFO` constant there.
The scripts write to a fixed working folder, set at the top of each.
