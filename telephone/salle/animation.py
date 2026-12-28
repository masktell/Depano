"""Main qui saisit le smartphone de la salle et l'amène devant l'aidant : images transparentes, à poser sur la salle.
Usage : blender --background --factory-startup --python animation.py -- <données MakeHuman> <peau> <faces de salle.py> <écrans> <sortie> [largeur=] [echantillons=] [images=0,10,...] [doigts=1 : seulement les doigts devant l'écran]
Même repère que salle.py : l'aidant est en (0, 0, 1.35)."""
import math
import os
import sys
import time

import bpy
import numpy as np
from mathutils import Matrix, Quaternion, Vector

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from main import Main

A = sys.argv[sys.argv.index('--') + 1:]
DONNEES, PEAU, SALLE, ECRANS, SORTIE = A[:5]
R = dict(a.split('=') for a in A[5:])
LARGEUR, ECHANTILLONS = int(R.get('largeur', 864)), int(R.get('echantillons', 32))
IPS, DUREE = 30, 2.7
N = round(IPS * DUREE)
OEIL, INCLINAISON = Vector((0, 0, 1.35)), math.radians(14)
CHAMP = .53 / .73 * 1080 / 1053        # largeur visible à une unité de distance, sur un téléphone en hauteur
RECUL = 2.0                            # à la fin, l'appareil est plus loin et l'objectif plus serré : moins de déformation
PART = .80                             # part de la largeur occupée par le smartphone à la fin
os.makedirs(SORTIE, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene
T = lambda x, y, z=0: Matrix.Translation((x, y, z))
Rx, Ry, Rz = (lambda a, k=k: Matrix.Rotation(math.radians(a), 4, k) for k in 'XYZ')
REGARD = Matrix.Translation(OEIL) @ Matrix.Rotation(math.radians(90) - INCLINAISON, 4, 'X')


def matiere(nom, couleur=(0, 0, 0), rugosite=.4, metal=0, image=None, force=1.5):
    m = bpy.data.materials.new(nom); m.use_nodes = True
    b = m.node_tree.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value, b.inputs['Roughness'].default_value, b.inputs['Metallic'].default_value = (*couleur, 1), rugosite, metal
    if image:
        i = m.node_tree.nodes.new('ShaderNodeTexImage'); i.image = bpy.data.images.load(image)
        m.node_tree.links.new(i.outputs[0], b.inputs['Emission Color']); b.inputs['Emission Strength'].default_value = force
    return m


def boite(c, d, r, mat, parent=None, place=Matrix.Identity(4)):
    import bmesh
    b = bmesh.new(); bmesh.ops.create_cube(b, size=1)
    for v in b.verts: v.co = Vector((c[0] + v.co.x * d[0], c[1] + v.co.y * d[1], c[2] + v.co.z * d[2]))
    if r: bmesh.ops.bevel(b, geom=b.edges[:], offset=r, segments=4, profile=.6, affect='EDGES')
    m = bpy.data.meshes.new('b'); b.to_mesh(m); b.free(); m.materials.append(mat)
    o = bpy.data.objects.new('b', m); sc.collection.objects.link(o)
    o.matrix_world = place
    if parent: o.parent = parent
    return o


# ------------------------------------------------------------------ smartphone : X à droite, Y vers le haut, Z vers l'aidant ; mêmes formes que dans salle.py
tel = bpy.data.objects.new('tel', None); sc.collection.objects.link(tel)
alu, noir = matiere('alu', (.42, .45, .48), .28, 1), matiere('noir', (.005, .006, .008), .3)
boite((0, 0, 0), (.0772, .1612, .0072), .0034, alu, tel); boite((0, 0, .0004), (.0750, .1590, .0086), .0036, noir, tel); boite((.0389, .028, 0), (.0010, .016, .003), 0, alu, tel)
m = bpy.data.meshes.new('e'); m.from_pydata([(-.035, -.076, .0051), (.035, -.076, .0051), (.035, .076, .0051), (-.035, .076, .0051)], [], [(0, 1, 2, 3)])
m.uv_layers.new().data.foreach_set('uv', (0, 0, 1, 0, 1, 1, 0, 1)); m.materials.append(matiere('ecran', rugosite=.25, image=os.path.join(ECRANS, 'telephone.png')))
e = bpy.data.objects.new('e', m); sc.collection.objects.link(e); e.parent = tel
SOCLE = T(.198, .592, .757) @ Rz(-9)
POSE = SOCLE @ T(0, 0, .003) @ Rx(-70) @ T(0, .0048, .080) @ Matrix(((1, 0, 0, 0), (0, 0, -1, 0), (0, 1, 0, 0), (0, 0, 0, 1)))
d = .0772 / (PART * CHAMP) * RECUL
u = d / RECUL * CHAMP                  # largeur visible à la fin, en mètres, dans le plan du smartphone
FIN = REGARD @ T(-.002, -.0135, -d)

# ------------------------------------------------------------------ bureau : il ne sert qu'à recevoir les ombres
bureau = [boite((0, .78, .735), (2.5, .80, .035), .006, matiere('bureau', (.02, .023, .029), .22, .1)), boite((0, .60, .7545), (.92, .34, .004), .0015, matiere('tissu', (.02, .026, .036), .9)),
          boite((0, .092, .010), (.062, .070, .020), .006, matiere('chassis', (.012, .014, .018), .32, .5), place=SOCLE)]
for o in bureau: o.is_shadow_catcher = True

# ------------------------------------------------------------------ lumière : la salle elle-même, plus ses lampes proches
def panorama(l=1024):
    F = {}
    for nom in ('avant', 'gauche', 'droite', 'haut', 'bas', 'arriere'):
        i = bpy.data.images.load(os.path.join(SALLE, nom + '.png')); i.colorspace_settings.name = 'Non-Color'; n = i.size[0]
        p = np.empty(n * n * 4, np.float32); i.pixels.foreach_get(p); F[nom] = p.reshape(n, n, 4)[..., :3]; bpy.data.images.remove(i)
    lon, lat = np.meshgrid((np.arange(l) + .5) / l * 2 * np.pi - np.pi, (np.arange(l // 2) + .5) / (l // 2) * np.pi - np.pi / 2)
    D = np.stack([np.cos(lat) * np.sin(lon), np.cos(lat) * np.cos(lon), np.sin(lat)], -1) @ np.array(REGARD.to_3x3())   # vers le repère de l'aidant
    a = np.abs(D); s = np.zeros(D.shape, np.float32)
    for nom, k, signe, x, y in (('avant', 2, -1, D[..., 0], D[..., 1]), ('arriere', 2, 1, -D[..., 0], D[..., 1]), ('droite', 0, 1, D[..., 2], D[..., 1]), ('gauche', 0, -1, -D[..., 2], D[..., 1]),
                                ('haut', 1, 1, D[..., 0], D[..., 2]), ('bas', 1, -1, D[..., 0], -D[..., 2])):
        q = (a[..., k] == a.max(-1)) & (D[..., k] * signe > 0); n = F[nom].shape[0]
        px, py = ((np.clip(c[q] / a[..., k][q] * .5 + .5, 0, .9999)) * n for c in (x, y))
        s[q] = F[nom][py.astype(int), px.astype(int)]
    s = np.clip(s, 0, .985) ** 2.2; s = s / (1.04 - s)
    i = bpy.data.images.new('salle', l, l // 2, float_buffer=True, is_data=False); i.colorspace_settings.name = 'Linear Rec.709'
    i.pixels.foreach_set(np.concatenate([s, np.ones((*s.shape[:2], 1), np.float32)], -1).astype(np.float32).ravel()); return i


w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True
t = w.node_tree.nodes.new('ShaderNodeTexEnvironment'); t.image = panorama()
w.node_tree.links.new(t.outputs[0], w.node_tree.nodes['Background'].inputs[0]); w.node_tree.nodes['Background'].inputs[1].default_value = 1.0


def lampe(p, vers, energie, couleur, l, h):
    a = bpy.data.lights.new('l', 'AREA'); a.energy, a.color, a.shape, a.size, a.size_y = energie, couleur, 'RECTANGLE', l, h
    o = bpy.data.objects.new('l', a); o.location, o.rotation_euler = p, (Vector(vers) - Vector(p)).to_track_quat('-Z', 'Y').to_euler(); sc.collection.objects.link(o)


lampe((0, .2, 2.95), (0, .6, .7), 26, (.6, .85, 1), 2.4, 1.4)
lampe((0, .69, 1.17), tuple(OEIL), 3.2, (.75, .9, 1), .53, .3)
lampe((-.75, .25, 1.75), (.1, .35, 1.1), 5.5, (1, .90, .80), .5, .5)   # réchauffe la peau

# ------------------------------------------------------------------ main et poses, dans le repère du smartphone
main = Main(DONNEES, PEAU, R.get('main') or os.path.join(SORTIE, 'main.blend'))


def place(p, avant, paume):
    y = Vector(avant).normalized(); z = -Vector(paume); z = (z - y * z.dot(y)).normalized(); x = y.cross(z)
    return Matrix.Translation(p) @ Matrix((x, y, z)).transposed().to_4x4()


BOITE = (.0386, .0806, .0043)
SAISIE = place(*eval(R['saisie'])) if 'saisie' in R else place((.1090, .0509, -.0149), (-1, .1155, -.179), (-.179, .0355, 1))
TENUE = place((.046, -.092, -.030), (-.47, .88, 0), (0, 0, 1))
prise = main.serrer(SAISIE, BOITE, {1: (.018, .030, .0135), 2: (-.062, .100, -.013), 3: (-.076, .068, -.013), 4: (-.066, .040, -.013), 5: (-.054, .013, -.013)},
                    {1: (0, 15, 20, 0), **{k: (4, 10, 6, 0) for k in range(2, 6)}})
tenue = main.serrer(TENUE, BOITE, {1: (.031, .016, .0145), 2: (-.020, .070, -.013), 3: (-.038, .022, .0085), 4: (-.039, -.004, .0085), 5: (-.038, -.028, .0085)},
                    {1: (-10, 10, 10, 0), 2: (0, 10, 6, 0), 3: (25, 55, 30, 0), 4: (25, 60, 34, 0), 5: (25, 60, 34, 0)})
ouverte = {1: (-26, 4, 4, 18), **{k: (0, 6, 4, (3.5 - k) * -3) for k in range(2, 6)}}
print('MAIN PRETE', flush=True)
GLISSE = {1: tuple((a + b) / 2 for a, b in zip(prise[1], tenue[1])), 2: (-6, 6, 4, 6), 3: (-8, 6, 4, 4), 4: (-8, 6, 4, 2), 5: (-8, 6, 4, 0)}
print('PRISE', prise, 'TENUE', tenue, flush=True)

lisse = lambda a, b, x: (lambda t: t * t * t * (t * (6 * t - 15) + 10))(min(1, max(0, (x - a) / (b - a))))


def entre(a, b, t):
    p, q = a.decompose()[:2], b.decompose()[:2]
    return Matrix.LocRotScale(p[0].lerp(q[0], t), p[1].slerp(q[1], t), None)


def melange(a, b, t): return {d: tuple(x + (y - x) * t for x, y in zip(a[d], b[d])) for d in a}


CONTACT, DEPART, ARRIVEE = .92, 1.00, 2.55


contact = []


def verifier():
    """Pour chaque instant, de combien (mm) l'axe de chaque doigt, épaissi, entre dans le smartphone."""
    for i in range(round(CONTACT * IPS) - 14, N + 1):
        poser(i); m, p, doigts = contact; q = p.inverted() @ m; faute = {}
        for d in range(1, 6):
            P = [q @ x for x in main.phalanges(d, doigts[d])]
            for a, b, r in zip(P, P[1:], (.0095, .0082, .0068)):
                for k in range(9):
                    x = a.lerp(b, k / 8); e = [abs(x[j]) - BOITE[j] for j in range(3)]
                    v = r - (math.sqrt(sum(max(y, 0) ** 2 for y in e)) + min(max(e), 0))
                    if d > 1 and abs(x.x) < (.0386 if d == 2 or p.translation.z < 1.0 else .026) and e[1] < 0 and x.z > 0: v = max(v, x.z + BOITE[2] + r)
                    if v > .0015: faute[d] = max(faute.get(d, 0), round(v * 1000, 1))
        print('INSTANT', i, faute, flush=True)


def places(s):
    """Place du smartphone et de la main, angles voulus des doigts, zoom et part du trajet, à l'instant s en secondes."""
    k = lisse(DEPART, ARRIVEE, s)
    zoom = 1 + (RECUL - 1) * lisse(DEPART + .1, ARRIVEE, s)
    # Le trajet est réglé sur ce que voit l'aidant : place à l'image et distance, pour ne jamais sortir du cadre.
    (x0, y0, z0), (x1, y1, z1) = (REGARD.inverted() @ q.translation for q in (POSE, FIN))
    z = math.exp(math.log(-z0) * (1 - k) + math.log(-z1) * k)
    k2 = lisse(DEPART, ARRIVEE - .25, s)
    ax, ay = (a / -za * (1 - k2) + b / -zb * RECUL * k2 for a, za, b, zb in ((x0, z0, x1, z1), (y0, z0, y1, z1)))
    p = entre(POSE, FIN, lisse(DEPART + .05, ARRIVEE - .1, s))
    p.translation = REGARD @ Vector((ax * z / zoom, ay * z / zoom, -z))
    g = lisse(DEPART + .15, ARRIVEE - .15, s)                                            # la paume passe derrière pendant le trajet
    h = entre(SAISIE, TENUE, g)
    h.translation += Vector((.008, 0, -.010)) * math.sin(math.pi * g)
    m = p @ h
    a = lisse(0, CONTACT, s)
    if a < 1:   # vient de la droite, passe le bord de l'appareil, puis glisse derrière lui
        b = min(1, a / .60)
        m = Matrix.Translation(Vector((.04, -.30, .05)) * (1 - b) ** 2 + p.to_3x3() @ Vector((.40 * (1 - a), 0, 0))) @ m
    doigts = melange(ouverte, prise, lisse(.05, .45, s))                                 # les doigts s'aplatissent avant de passer dessous
    doigts[1] = melange(ouverte, prise, lisse(CONTACT - .30, CONTACT, s))[1]             # le pouce se pose à la fin
    if g > 0:   # les doigts se déplient derrière l'appareil, puis se referment sur l'autre bord
        doigts = melange(doigts, GLISSE, lisse(0, .35, g)) if g < .55 else melange(GLISSE, tenue, lisse(.55, 1, g))
        doigts[2] = melange(prise, tenue, g)[2]   # l'index reste derrière, avec les autres
    return p, m, doigts, zoom, g


def preparer():
    """Angles des doigts à chaque instant : ils contournent le smartphone, puis le mouvement est adouci."""
    suite, avant = [], None
    for i in range(N + 1):
        p, m, doigts, _, g = places(i / IPS)
        # À la prise, les doigts ont déjà la forme qui touche le smartphone.
        avant = main.repousser(p.inverted() @ m, BOITE, doigts, avant) if g > 0 else doigts; suite.append(avant)
    poids = {-2: .1, -1: .2, 0: .4, 1: .2, 2: .1}
    return [{d: tuple(sum(w * suite[min(N, max(0, i + e))][d][k] for e, w in poids.items()) for k in range(4)) for d in range(1, 6)} for i in range(N + 1)]


SUITE = preparer()


def poser(i):
    p, m, _, zoom, g = places(i / IPS)
    tel.matrix_world = p
    contact[:] = [m, p, SUITE[i]]
    main.poser(m, SUITE[i], (-20 * (1 - g), 17 * (1 - g)))
    cam.data.angle = 2 * math.atan(CHAMP / 2 / zoom)


cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); sc.collection.objects.link(cam); sc.camera = cam
cam.data.clip_start, cam.data.sensor_fit, cam.matrix_world = .01, 'HORIZONTAL', REGARD

# ------------------------------------------------------------------ calcul
sc.render.engine = 'CYCLES'
cy = sc.cycles
cy.device, cy.use_denoising, cy.denoiser, cy.max_bounces, cy.sample_clamp_indirect = 'CPU', True, 'OPENIMAGEDENOISE', 4, 4
cy.samples, cy.use_adaptive_sampling, cy.adaptive_threshold = ECHANTILLONS, True, .05
sc.render.film_transparent = True
sc.render.use_persistent_data = True
sc.view_settings.view_transform, sc.view_settings.look, sc.view_settings.exposure = 'AgX', 'AgX - Medium High Contrast', .35
sc.render.image_settings.file_format, sc.render.image_settings.color_mode = 'PNG', 'RGBA'
sc.render.resolution_x, sc.render.resolution_y = LARGEUR, LARGEUR * 20 // 9
if 'bas' in R:   # aperçu : seulement le bas de l'image
    sc.render.use_border, sc.render.use_crop_to_border, sc.render.border_min_x, sc.render.border_max_x, sc.render.border_min_y, sc.render.border_max_y = True, True, .45, 1, .05, .42
def cadrer():
    """Limite le calcul à la main, au smartphone et à leurs ombres."""
    g = bpy.context.evaluated_depsgraph_get(); P = []
    for o in [main.os, *main.os.children, *tel.children]:
        if o.type != 'MESH': continue
        e = o.evaluated_get(g); n = len(e.data.vertices); c = np.empty(n * 3, np.float32); e.data.vertices.foreach_get('co', c)
        P.append(c.reshape(-1, 3) @ np.array(e.matrix_world.to_3x3()).T + np.array(e.matrix_world.translation))
    V = (np.concatenate(P) - np.array(OEIL)) @ np.array(REGARD.to_3x3()); V = V[V[:, 2] < -.02]
    t = math.tan(cam.data.angle / 2); x, y = V[:, 0] / -V[:, 2] / t / 2 + .5, V[:, 1] / -V[:, 2] / t / 2 * 9 / 20 + .5
    r = sc.render; r.use_border = True
    r.border_min_x, r.border_max_x, r.border_min_y, r.border_max_y = (float(np.clip(v, 0, 1)) for v in (x.min() - .10, x.max() + .10, y.min() - .06, y.max() + .03))


DOIGTS_SEULS = 'doigts' in R


def preparer_calcul():
    if not DOIGTS_SEULS: 'bas' in R or cadrer(); return
    # Seulement ce qui passe devant l'écran : le reste est caché par le smartphone, découpé dans l'image.
    for o in bpy.data.objects:
        if o.is_shadow_catcher: o.hide_render = True
    for o in tel.children: o.is_holdout = True


if 'verifier' in R: verifier(); sys.exit()
for i in ([int(x) for x in R['images'].split(',')] if 'images' in R else range(N + 1)):
    f = os.path.join(SORTIE, f'{i:03d}{"_doigts" * DOIGTS_SEULS}.png')
    if os.path.exists(f) and 'images' not in R: continue
    t = time.time(); poser(i); preparer_calcul(); sc.render.filepath = f; bpy.ops.render.render(write_still=True)
    print('IMAGE', i, round(time.time() - t, 1), 's', flush=True)
