import bpy
D = '/tmp/claude-0/s/232548558242/scratchpad/blend/'
bpy.ops.wm.open_mainfile(filepath=D + 'kills.blend')
bpy.ops.export_scene.gltf(filepath=D + 'kills.glb', export_format='GLB', export_cameras=True, export_lights=False,
    export_animations=True, export_animation_mode='SCENE', export_force_sampling=True, export_frame_step=1,
    export_optimize_animation_size=True, export_apply=False, export_skins=True, export_def_bones=False, export_yup=True)
print('exported')
