"""Convertit les faces calculées par salle.py pour l'application :
blender --background --factory-startup --python convertir.py -- <dossier des faces> <assets/salle>"""
import os
import shutil
import sys

import bpy

source, cible = sys.argv[sys.argv.index('--') + 1:]
os.makedirs(cible, exist_ok=True)
scene = bpy.context.scene
scene.view_settings.view_transform = 'Standard'   # couleurs déjà réglées au calcul
scene.render.image_settings.file_format, scene.render.image_settings.quality = 'WEBP', 88
scene.render.image_settings.color_mode = 'RGB'
for face in ('avant', 'gauche', 'droite', 'haut', 'bas', 'arriere'):
    bpy.data.images.load(os.path.join(source, face + '.png')).save_render(os.path.join(cible, face + '.webp'), scene=scene)
shutil.copy(os.path.join(source, 'points.bin'), cible)
