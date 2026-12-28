"""Adoucit l'ombre au bord de la zone calculée par animation.py, avant film.ps1 :
blender --background --factory-startup --python ombre.py -- <images d'animation.py> <images adoucies>"""
import glob
import os
import sys

import bpy
import numpy as np

source, cible = sys.argv[sys.argv.index('--') + 1:]
os.makedirs(cible, exist_ok=True)
for chemin in sorted(glob.glob(os.path.join(source, '[0-9][0-9][0-9].png'))):
    image = bpy.data.images.load(chemin); image.alpha_mode = 'CHANNEL_PACKED'
    l, h = image.size
    p = np.empty(l * h * 4, np.float32); image.pixels.foreach_get(p); p = p.reshape(h, l, 4)
    vus = np.argwhere(p[:, :, 3] > 0)                       # lignes de bas en haut
    gauche, haut = vus[:, 1].min(), vus[:, 0].max()
    # La main et le smartphone sont toujours plus loin du bord que cette largeur.
    fondu = lambda d: (lambda t: t * t * (3 - 2 * t))(np.clip(d / (.08 * l), 0, 1))
    if gauche > 0: p[:, :, 3] *= fondu(np.arange(l) - gauche)[None, :]
    if haut < h - 1: p[:, :, 3] *= fondu(haut - np.arange(h))[:, None]
    image.pixels.foreach_set(p.ravel()); image.filepath_raw = os.path.join(cible, os.path.basename(chemin)); image.file_format = 'PNG'; image.save()
    bpy.data.images.remove(image)
