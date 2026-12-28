"""Salle de supervision vue par Dépano S : une image à 360° calculée autour du point de vue, et les points lumineux animés.
Usage : blender --background --factory-startup --python salle.py -- <dossier des écrans> <sortie> [apercu] [faces ou zones à calculer]
Zones, parties de la face avant : ecran_droit, telephone, et sans_telephone, le bureau que découvre la main d'animation.py en prenant le smartphone.
Mètres. L'aidant est en (0, 0, 1.35) et regarde vers +Y, un peu vers le bas : l'écran du PC est face à lui."""
import bpy, math, os, struct, sys, time
import numpy as np
from mathutils import Matrix, Vector

ECRANS, SORTIE = sys.argv[sys.argv.index('--') + 1:][:2]
APERCU, SANS_TELEPHONE = 'apercu' in sys.argv, 'sans_telephone' in sys.argv
OEIL, INCLINAISON, DISTANCE, LARGEUR = Vector((0, 0, 1.35)), math.radians(14), .73, .53
rng = np.random.default_rng(5)
bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene

# ------------------------------------------------------------------ matières : couleur, rugosité, métal, (couleur, force) émise
MAT = dict(
    sol=((.028, .034, .044), .16, .0), joint=((.006, .007, .009), .5, 0), mur=((.045, .058, .078), .55, 0), panneau=((.07, .088, .115), .4, .2),
    plafond=((.022, .027, .035), .7, 0), chassis=((.012, .014, .018), .32, .5), facade=((.030, .035, .043), .34, .6), alu=((.42, .45, .48), .28, 1),
    noir=((.005, .006, .008), .3, 0), grille=((.016, .019, .024), .45, .6), bleu=((.014, .05, .11), .3, .3), port=((.002, .002, .003), .4, 0),
    bureau=((.020, .023, .029), .22, .1), touche=((.024, .028, .036), .42, 0), tasse=((.02, .32, .38), .2, 0), cafe=((.02, .008, .004), .1, 0),
    papier=((.55, .57, .58), .8, 0), tissu=((.02, .026, .036), .9, 0), feuille=((.03, .17, .06), .5, 0), rouge=((.5, .03, .02), .35, 0),
    c_cyan=((.03, .45, .55), .35, 0), c_bleu=((.015, .10, .48), .35, 0), c_vert=((.03, .42, .17), .35, 0), c_jaune=((.78, .44, .02), .35, 0),
    encre=((0, 0, 0), 1, 0, (.75, .95, 1), 1.6), terre=((.035, .022, .014), .9, 0), pot=((.42, .44, .46), .6, 0), postit=((.80, .58, .05), .8, 0), orange=((.85, .26, .02), .4, 0),
    c_rouge=((.55, .02, .02), .3, 0), c_blanc=((.62, .66, .70), .35, 0), c_noir=((.010, .011, .013), .4, 0),
    dalle=((1, 1, 1), 1, 0, (.80, .92, 1), 7), neon=((0, 0, 0), 1, 0, (.10, .78, 1), 9), neon_doux=((0, 0, 0), 1, 0, (.06, .62, .85), 2.6),
    enseigne=((0, 0, 0), 1, 0, (.16, .85, 1), 12), chaud=((0, 0, 0), 1, 0, (1, .55, .22), 14), sortie=((0, 0, 0), 1, 0, (.05, 1, .30), 4),
    led_bleue=((0, 0, 0), 1, 0, (.05, .35, 1), 9), led_verte=((0, 0, 0), 1, 0, (.10, 1, .35), 6), led_orange=((0, 0, 0), 1, 0, (1, .35, .03), 7))
matieres = {}


def matiere(nom):
    if nom in matieres: return matieres[nom]
    m = matieres[nom] = bpy.data.materials.new(nom)
    m.use_nodes = True
    b = m.node_tree.nodes['Principled BSDF']
    if nom.startswith('ecran_'):
        i = m.node_tree.nodes.new('ShaderNodeTexImage')
        i.image = bpy.data.images.load(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'site.jpg') if nom == 'ecran_site' else os.path.join(ECRANS, nom[6:] + '.png'))
        b.inputs['Base Color'].default_value = (0, 0, 0, 1)
        b.inputs['Roughness'].default_value = .25
        m.node_tree.links.new(i.outputs[0], b.inputs['Emission Color'])
        b.inputs['Emission Strength'].default_value = 2.2 if nom == 'ecran_mur' else 1.5
        return m
    couleur, rugosite, metal, *emis = MAT[nom]
    b.inputs['Base Color'].default_value = (*couleur, 1)
    b.inputs['Roughness'].default_value = rugosite
    b.inputs['Metallic'].default_value = metal
    if emis:
        b.inputs['Emission Color'].default_value = (*emis[0], 1)
        b.inputs['Emission Strength'].default_value = emis[1]
    return m


# ------------------------------------------------------------------ formes, réunies en un maillage par matière
lots, pile = {}, [Matrix.Identity(4)]
COINS = [(x, y, z) for x in (-.5, .5) for y in (-.5, .5) for z in (-.5, .5)]
FACES = [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)]


class ici:
    def __init__(self, *m): self.m = m
    def __enter__(self):
        g = pile[-1]
        for m in self.m: g = g @ m
        pile.append(g)
    def __exit__(self, *_): pile.pop()


T = lambda x, y, z=0: Matrix.Translation((x, y, z))
Rx, Ry, Rz = (lambda a, k=k: Matrix.Rotation(math.radians(a), 4, k) for k in 'XYZ')


def ajouter(mat, sommets, faces, uv=None, lisse=False):
    V, F, U, S = lots.setdefault(mat, ([], [], [], []))
    k, g = len(V), pile[-1]
    V += [tuple(g @ Vector(p)) for p in sommets]
    F += [tuple(i + k for i in f) for f in faces]
    for f in faces: U += [uv[i] for i in f] if uv else [(0, 0)] * len(f)
    S += [lisse] * len(faces)


def boite(mat, c, d, r=0):
    if r <= 0: return ajouter(mat, [(c[0] + x * d[0], c[1] + y * d[1], c[2] + z * d[2]) for x, y, z in COINS], FACES)
    # Arêtes adoucies : trois boîtes imbriquées donneraient des angles vifs, un biseau accroche la lumière.
    import bmesh
    b = bmesh.new()
    bmesh.ops.create_cube(b, size=1)
    for v in b.verts: v.co = Vector((c[0] + v.co.x * d[0], c[1] + v.co.y * d[1], c[2] + v.co.z * d[2]))
    bmesh.ops.bevel(b, geom=b.edges[:], offset=r, segments=3, profile=.6, affect='EDGES')
    b.verts.index_update()
    ajouter(mat, [v.co.copy() for v in b.verts], [tuple(v.index for v in f.verts) for f in b.faces])
    b.free()


def rond(mat, a, b, r, n=20, r2=None):
    a, b = Vector(a), Vector(b)
    q = (b - a).to_track_quat('Z', 'Y').to_matrix()
    r2 = r if r2 is None else r2
    P = [p + q @ Vector((math.cos(2 * math.pi * i / n) * R, math.sin(2 * math.pi * i / n) * R, 0)) for p, R in ((a, r), (b, r2)) for i in range(n)]
    ajouter(mat, P, [(i, (i + 1) % n, n + (i + 1) % n, n + i) for i in range(n)], lisse=True)
    ajouter(mat, P, [tuple(range(n))[::-1], tuple(range(n, 2 * n))])


def ellipsoide(mat, c, d, n=24):   # d : demi-axes
    P = [(c[0] + d[0] * math.sin(math.pi * i / 12) * math.cos(2 * math.pi * j / n), c[1] + d[1] * math.sin(math.pi * i / 12) * math.sin(2 * math.pi * j / n), c[2] + d[2] * math.cos(math.pi * i / 12)) for i in range(13) for j in range(n)]
    ajouter(mat, P, [((i + 1) * n + j, (i + 1) * n + (j + 1) % n, i * n + (j + 1) % n, i * n + j) for i in range(12) for j in range(n)], lisse=True)


def courbe(P, k):
    P = [Vector(p) for p in P]
    Q, o = [P[0] * 2 - P[1]] + P + [P[-1] * 2 - P[-2]], []
    for i in range(1, len(Q) - 2):
        a, b, c, d = Q[i - 1:i + 3]
        for e in range(k):
            t = e / k
            o.append((b * 2 + (c - a) * t + (a * 2 - b * 5 + c * 4 - d) * t * t + (b * 3 - a - c * 3 + d) * t ** 3) * .5)
    return o + [P[-1]]


def cable(mat, P, r=.004, n=7, k=8):
    P = courbe(P, k)
    V = []
    for i, p in enumerate(P):
        u = (P[min(i + 1, len(P) - 1)] - P[max(i - 1, 0)]).normalized()
        w = u.cross(Vector((.13, .31, .94)) if abs(u.z) < .9 else Vector((1, .1, 0))).normalized()
        g = u.cross(w)
        V += [p + (w * math.cos(2 * math.pi * j / n) + g * math.sin(2 * math.pi * j / n)) * r for j in range(n)]
    ajouter(mat, V, [(i * n + j, i * n + (j + 1) % n, (i + 1) * n + (j + 1) % n, (i + 1) * n + j) for i in range(len(P) - 1) for j in range(n)], lisse=True)
    return [pile[-1] @ p for p in P]


def ecran(nom, c, l, h):   # tourné vers -Y
    x, y, z = c
    ajouter('ecran_' + nom, [(x - l / 2, y, z - h / 2), (x + l / 2, y, z - h / 2), (x + l / 2, y, z + h / 2), (x - l / 2, y, z + h / 2)],
            [(0, 1, 2, 3)], [(0, 0), (1, 0), (1, 1), (0, 1)])


def texte(t, taille, c, mat, relief=.0):   # tourné vers -Y
    k = bpy.data.curves.new('t', 'FONT')
    k.body, k.size, k.align_x, k.align_y, k.extrude = t, taille, 'CENTER', 'CENTER', relief
    k.font = bpy.data.fonts.load('C:/Windows/Fonts/segoeuib.ttf', check_existing=True)
    o = bpy.data.objects.new('t', k)
    sc.collection.objects.link(o)
    bpy.context.view_layer.update()
    m = o.evaluated_get(bpy.context.evaluated_depsgraph_get()).to_mesh()
    with ici(T(*c), Rx(90)): ajouter(mat, [v.co.copy() for v in m.vertices], [tuple(p.vertices) for p in m.polygons])
    bpy.data.objects.remove(o)


# ------------------------------------------------------------------ points animés : genre 0 activité, 1 disque, 2 lent, 3 impulsion le long d'un câble
points = []


def point(p, couleur, genre, phase=0., taille=.004): points.append((pile[-1] @ Vector(p), couleur, genre, phase, taille))


def impulsions(P, couleur, pas=.022):   # la phase est la distance parcourue
    s, reste, depart = 0., 0., rng.random() * 6
    for a, b in zip(P[:-1], P[1:]):
        l = (b - a).length
        while reste < l:
            points.append((a.lerp(b, reste / l), couleur, 3, depart + s + reste, .0055))
            reste += pas
        reste -= l
        s += l


CYAN, VERT, ORANGE, BLEU, BLANC = range(5)

# ------------------------------------------------------------------ baies : face avant vers -Y, 0,6 m de large, 42 emplacements
U, BAS, HAUT = .04445, .10, 2.06


def serveur(z, n):
    h = n * U - .003
    boite('facade', (0, .0, z + h / 2), (.445, .02, h))
    for s in (-1, 1): boite('alu', (s * .234, -.002, z + h / 2), (.02, .018, h * .9))
    if n == 1:
        for i in range(8):
            x = -.150 + i * .034
            boite('grille', (x, -.012, z + h / 2), (.031, .008, h * .8))
            boite('led_bleue', (x - .011, -.0165, z + h * .72), (.003, .002, .003))
            if rng.random() < .5: point((x - .011, -.018, z + h * .3), VERT, 1)
        boite('grille', (.155, -.011, z + h / 2), (.08, .006, h * .7))
    else:
        for i in range(4):
            for j in range(n + (n > 2)):
                q = h / (n + (n > 2))
                boite('grille', (-.153 + i * .102, -.012, z + q * (j + .5)), (.097, .01, q * .86))
                boite('alu', (-.153 + i * .102 + .038, -.019, z + q * (j + .5)), (.005, .006, q * .6))
                boite('led_bleue', (-.153 + i * .102 - .043, -.018, z + q * (j + .68)), (.0035, .002, .0035))
                if rng.random() < .55: point((-.153 + i * .102 - .043, -.02, z + q * (j + .32)), VERT if rng.random() < .94 else ORANGE, 1)
    boite('led_verte', (.212, -.0115, z + h / 2), (.004, .003, .004))
    if rng.random() < .8: point((-.213, -.0125, z + h / 2), CYAN, 2, rng.random())


def reseau(z, couleurs, proche):
    h = U - .003
    for q, mat in ((0, 'bleu'), (2 * U, 'facade')):
        boite(mat, (0, 0, z + q + h / 2), (.445, .02, h))
        for s in (-1, 1): boite('alu', (s * .234, -.002, z + q + h / 2), (.02, .018, h * .9))
        for i in range(24): boite('port', (-.19 + i * .0148 + (i // 6) * .006, -.0108, z + q + h * .42), (.0118, .003, .016))
    for i in range(24):
        x = -.19 + i * .0148 + (i // 6) * .006
        if rng.random() < .75: point((x, -.013, z + h * .86), VERT if rng.random() < .85 else ORANGE, 0)
        if rng.random() < .82:
            j = int(np.clip(i + rng.integers(-3, 4), 0, 23))
            x2, s = -.19 + j * .0148 + (j // 6) * .006, .05 + .03 * rng.random()
            cable(couleurs[(i // 6) % len(couleurs)], [(x, -.012, z + h * .42), (x, -.012 - s * .7, z + h * .5), ((x + x2) / 2, -.012 - s, z + U * 1.2),
                  (x2, -.012 - s * .7, z + 2 * U + h * .35), (x2, -.012, z + 2 * U + h * .42)], .0032, 6 if proche else 4, 6 if proche else 3)
        elif proche:
            c = 1 if x > 0 else -1
            cable(couleurs[(i // 6 + 1) % len(couleurs)], [(x, -.012, z + h * .42), (x + c * .02, -.06, z), (c * .20, -.075, z - .06), (c * .262, -.04, z - .2), (c * .262, -.03, .12)], .0032, 5, 5)


def baie(k, proche):
    for s in (-1, 1): boite('chassis', (s * .278, .02, 1.08), (.044, .06, 2.12))
    boite('chassis', (0, .5, .05), (.6, 1.0, .1)); boite('chassis', (0, .5, 2.13), (.6, 1.0, .06)); boite('port', (0, .03, 1.08), (.52, .01, 2.05))
    for s in (-1, 1): boite('chassis', (s * .298, .5, 1.08), (.004, .98, 2.1))
    boite('neon', (-.3, -.012, 1.1), (.008, .008, 1.98))
    boite('noir', (0, -.012, 2.13), (.2, .006, .04)); texte(f'{"AB"[k > 20]}{k % 20 + 1:02d}', .032, (0, -.016, 2.13), 'neon_doux')
    z, brassage = BAS, (13, 14, 33, 34)
    u = 0
    while u < 42:
        if u in (15, 31) and (k + u // 16) % 2:
            reseau(BAS + u * U, [('c_cyan', 'c_bleu', 'c_blanc'), ('c_vert', 'c_blanc', 'c_cyan'), ('c_jaune', 'c_bleu', 'c_cyan')][k % 3], proche); u += 4; continue
        n = int(rng.choice([1, 1, 2, 2, 4]))
        limite = 15 if u < 15 else 31 if u < 31 else 42
        n = min(n, limite - u)
        if n == 3: n = 2
        if rng.random() < .07: boite('noir', (0, 0, BAS + (u + n / 2) * U), (.48, .006, n * U - .003))
        else: serveur(BAS + u * U, n)
        u += n


# ------------------------------------------------------------------ pièce
ALLEE, FOND, H, ARRIERE, COTE = .98, 7.2, 3.05, -3.0, 3.1
boite('joint', (0, 2.1, -.02), (6.4, 10.6, .02))
for i in range(-5, 6):
    for j in range(-5, 13): boite('sol', (i * .6, j * .6 + .2, -.005), (.594, .594, .012))
boite('plafond', (0, 2.1, H + .05), (6.6, 10.8, .1))
boite('mur', (0, FOND + .06, H / 2), (6.6, .1, H)); boite('mur', (0, ARRIERE - .06, H / 2), (6.6, .1, H))
for s in (-1, 1): boite('mur', (s * (COTE + .06), 2.1, H / 2), (.1, 10.6, H))
for s in (-1, 1):
    boite('neon_doux', (s * .72, 4.2, .002), (.018, 5.6, .006))
    boite('alu', (s * .72, 4.2, .0), (.034, 5.6, .006))
# baies de part et d'autre de l'allée, tournées vers elle
for s in (-1, 1):
    for i in range(9):
        with ici(T(s * ALLEE, 1.62 + i * .605), Rz(-90 * s)): baie(i + (20 if s > 0 else 0), i < 4)
    boite('panneau', (s * (ALLEE + .5), 1.305, 1.08), (1.0, .02, 2.16)); boite('neon', (s * ALLEE, 1.292, 1.08), (.01, .01, 2.16))
    with ici(T(s * (ALLEE + .5), 1.292)): texte('ALLÉE ' + 'AB'[s > 0], .15, (0, -.004, 1.75), 'neon_doux')
    for q in range(12): boite('port', (s * (ALLEE + .5), 1.293, .35 + q * .055), (.7, .004, .02))
# plafonniers, chemins de câbles et descentes
for s in (-1, 1): boite('neon', (s * (COTE - .02), -.9, H - .10), (.012, 4.1, .012))
boite('neon', (0, ARRIERE + .02, H - .10), (6.0, .012, .012))
for i in range(5): boite('dalle', (0, 1.9 + i * 1.25, H - .012), (.10, .95, .02)); boite('alu', (0, 1.9 + i * 1.25, H - .006), (.15, 1.0, .02))
for s in (-1, 1): boite('dalle', (s * 1.7, -1.0, H - .012), (.10, 1.9, .02)); boite('alu', (s * 1.7, -1.0, H - .006), (.15, 1.95, .02))
FAISCEAUX = ['c_cyan', 'c_bleu', 'c_noir', 'c_jaune', 'c_blanc', 'c_cyan', 'c_noir', 'c_vert', 'c_bleu', 'c_cyan']
for s in (-1, 1):
    x0, z0 = s * .80, 2.50
    for q in (-1, 1): boite('alu', (x0 + q * .19, 3.0, z0), (.012, 8.4, .06))
    for i in range(28): boite('alu', (x0, -1.0 + i * .3, z0 - .02), (.38, .025, .012))
    for i in range(7):
        for q in (-1, 1): rond('alu', (x0 + q * .19, -.8 + i * 1.3, z0), (x0 + q * .19, -.8 + i * 1.3, H), .005, 6)
    for i, mat in enumerate(FAISCEAUX * 2):
        x, z = x0 - .15 + (i % 10) * .033, z0 + .006 + (i // 10) * .022
        P = cable(mat, [(x + rng.normal(0, .006), y, z + rng.normal(0, .003)) for y in np.arange(-1.2, FOND, .55)], .011, 8, 4)
        if i >= 10 and i % 2: impulsions([p + Vector((0, 0, -.0)) for p in P], CYAN if i % 4 == 1 else VERT)
    for i in range(9):   # vers chaque baie
        y = 1.62 + i * .605
        for q in range(7):
            mat, y2 = FAISCEAUX[(i + q) % 10], y - .2 + q * .066
            P = cable(mat, [(x0 + s * .02, y2 - .18, z0 + .03), (x0 + s * .15, y2 - .05, z0 + .05), (x0 + s * .27, y2, z0 - .06), (s * (ALLEE + .10), y2, 2.32), (s * (ALLEE + .12), y2, 2.14)], .008, 7, 6)
            if q in (2, 5) and i < 6: impulsions(P, CYAN)
# mur d'images au fond
with ici(T(0, FOND - .10, 0)):
    boite('noir', (0, .02, 1.72), (2.06, .06, 1.02)); ecran('mur', (0, -.012, 1.72), 2.0, .9375)
    for x in (-.333, .333): boite('noir', (x, -.013, 1.72), (.006, .002, .94))
    boite('neon', (0, -.0, 2.26), (2.06, .01, .01)); texte('SUPERVISION', .13, (0, .0, 2.42), 'enseigne')

# ------------------------------------------------------------------ poste de l'aidant
boite('bureau', (0, .78, .735), (2.5, .80, .035), .006); boite('neon', (0, 1.186, .722), (2.46, .008, .008)); boite('neon', (0, .384, .714), (2.40, .006, .006))
for s in (-1, 1): boite('chassis', (s * 1.17, .8, .36), (.05, .7, .72), .008)
boite('tissu', (0, .60, .7545), (.92, .34, .004), .0015)
centre = Vector((0, DISTANCE * math.cos(INCLINAISON), OEIL.z - DISTANCE * math.sin(INCLINAISON)))
# pied de l'écran : l'écran lui-même est dessiné par le téléphone
boite('alu', (0, centre.y + .055, .90), (.055, .022, .30), .008); boite('alu', (0, centre.y + .035, .758), (.27, .19, .010), .004)
boite('chassis', (0, centre.y + .035, centre.z + .01), (.30, .03, .14), .008)
# clavier rétroéclairé, souris sans fil
TOUCHES = (['²', '1', '2', '3', '4', '5', '6', '7', '8', '9', '0', ')', '=', 'Retour'], ['Tab', *'AZERTYUIOP^$', '*'], ['Verr', *'QSDFGHJKLM', 'ù', 'Entrée'],
           ['Maj', *'WXCVBN,;:', '!', 'Maj'], ['Ctrl', 'Win', 'Alt', '', 'AltGr', 'Fn', 'Ctrl'])
with ici(T(-.03, .515, .757), Rx(3)):
    boite('chassis', (0, 0, .006), (.36, .125, .012), .004); boite('neon_doux', (0, 0, .0125), (.345, .108, .001))
    for j in range(5):
        x = -.170
        for l, nom in zip(([1] * 13 + [2], [1.5] + [1] * 12 + [1.5], [1.8] + [1] * 11 + [2.2], [2.3] + [1] * 10 + [2.7], [1.4, 1.2, 1.2, 6, 1.2, 1.2, 2.8])[4 - j], TOUCHES[4 - j]):
            d = l * .02267
            boite('touche', (x + d / 2, -.042 + j * .021, .0175), (d - .0032, .0178, .009), .0022)
            if nom:
                with ici(T(x + d / 2, -.042 + j * .021, .0221), Rx(-90)): texte(nom, .0145 if len(nom) == 1 else .0082, (0, 0, 0), 'encre')
            x += d
with ici(T(.235, .52, .757)):
    boite('chassis', (0, 0, .014), (.056, .100, .028), .0125); boite('neon', (0, .024, .0275), (.005, .018, .003))
# écrans d'appoint
for s, nom in ((-1, 'gauche'), (1, 'site')):
    with ici(T(s * .66, .74), Rz(-s * 36)):
        boite('noir', (0, .012, 1.13), (.56, .022, .33), .004); ecran(nom, (0, -.0005, 1.13), .54, .304)
        boite('alu', (0, .04, .90), (.05, .02, .30), .006); boite('alu', (0, .03, .758), (.24, .17, .010), .004)
# petit commutateur et ses cordons, tasse, carnet, lampe, casque
with ici(T(-.50, .56, .755), Rz(14)):
    boite('bleu', (0, 0, .02), (.21, .11, .038), .004)
    for i in range(8):
        x = -.082 + i * .0235
        boite('port', (x, -.0555, .017), (.017, .002, .014)); point((x, -.0565, .031), VERT if i % 5 else ORANGE, 0, 0, .0045)
        if i not in (3, 6):
            P = cable(['c_cyan', 'c_jaune', 'c_bleu', 'c_vert', 'c_blanc'][i % 5], [(x, -.054, .017), (x, -.085, .014), (x - .03 - i * .006, -.12 - .004 * i, .004), (-.17 - i * .009, -.09, .004), (-.23 - i * .008, .05, .004), (-.25 - i * .008, .5, .004), (-.25 - i * .008, .64, -.04)], .0028, 8, 10)
            if i % 2 == 0: impulsions(P, CYAN, .009)
with ici(T(.46, .56, .753)):
    rond('tasse', (0, 0, 0), (0, 0, .092), .038, 40, .041); rond('cafe', (0, 0, .0925), (0, 0, .0930), .037, 40)
    cable('tasse', [(.039, 0, .072), (.066, 0, .070), (.068, 0, .036), (.038, 0, .022)], .0052, 10)
# autour du pied de l'écran : pot à crayons, plante grasse, cube, manchot royal, smartphone sur son socle ; plus à droite, bloc de notes
with ici(T(-.195, .835, .753)):
    rond('chassis', (0, 0, 0), (0, 0, .085), .031, 40, .033); rond('port', (0, 0, .0852), (0, 0, .0856), .030, 40); rond('neon_doux', (0, 0, .012), (0, 0, .015), .0318, 40)
    for a, d, mat in ((200, .013, 'c_jaune'), (290, .016, 'c_rouge'), (30, .014, 'c_cyan'), (110, .012, 'alu')):
        u = Vector((math.cos(math.radians(a)), math.sin(math.radians(a)), 0))
        p, q = u * d * .3 + Vector((0, 0, .03)), u * d * 1.9 + Vector((0, 0, .145))
        rond(mat, p, q, .0036, 8); rond('papier' if mat != 'alu' else 'alu', q, q + (q - p).normalized() * .010, .0036, 8, .0006)
with ici(T(-.272, .77, .753)):
    rond('pot', (0, 0, 0), (0, 0, .052), .030, 40, .038); rond('terre', (0, 0, .0495), (0, 0, .0525), .035, 40)
    for couche, (n, l, e) in enumerate(((9, .050, .30), (8, .046, .62), (6, .038, .95), (4, .028, 1.25))):
        for i in range(n):
            a = 6.283 * (i + couche * .5) / n
            d, w = Vector((math.cos(a) * math.cos(e), math.sin(a) * math.cos(e), math.sin(e))), Vector((-math.sin(a), math.cos(a), 0))
            b, h = Vector((0, 0, .052)), d.cross(w) * -.004
            ajouter('feuille', [b, b + d * l * .55 - w * .0095, b + d * l, b + d * l * .55 + w * .0095, b + d * l * .5 + h, b + d * l * .5 - h], [(0, 1, 4), (1, 2, 4), (2, 3, 4), (3, 0, 4), (1, 0, 5), (2, 1, 5), (3, 2, 5), (0, 3, 5)], lisse=True)
with ici(T(-.205, .655, .757), Rz(24)):
    boite('noir', (0, 0, .024), (.047, .047, .047), .002)
    for i in range(3):
        for j in range(3):
            c = ['c_rouge', 'c_jaune', 'c_vert', 'c_bleu', 'papier', 'orange']
            a, b = (i - 1) * .0155, (j - 1) * .0155
            boite(c[(i * 2 + j * 3) % 6], (a, b, .0477), (.0138, .0138, .0008)); boite(c[(i + j * 2 + 1) % 6], (a, -.0237, .024 + b), (.0138, .0008, .0138)); boite(c[(i * 3 + j + 2) % 6], (.0237, a, .024 + b), (.0008, .0138, .0138))
with ici(T(.205, .875, .753), Rz(-14)):
    rond('papier', (0, 0, 0), (0, 0, .008), .040, 40, .037)
    for s in (-1, 1):
        ellipsoide('c_noir', (s * .011, -.012, .011), (.009, .015, .005))
        with ici(T(s * .0275, .001, .060), Ry(-s * 14)): ellipsoide('c_noir', (0, 0, 0), (.0045, .012, .031))
    ellipsoide('facade', (0, .003, .052), (.027, .024, .044)); ellipsoide('papier', (0, -.0045, .049), (.0225, .0205, .039)); ellipsoide('c_jaune', (0, -.0085, .081), (.012, .0125, .010))
    ellipsoide('c_noir', (0, 0, .101), (.0165, .0175, .017))
    for s in (-1, 1): ellipsoide('orange', (s * .0118, -.003, .100), (.0058, .0085, .0095)); ellipsoide('papier', (s * .0085, -.0138, .106), (.0017, .0017, .0017))
    rond('c_noir', (0, -.014, .102), (0, -.034, .100), .0042, 14, .0010); rond('orange', (0, -.015, .0995), (0, -.029, .0988), .0034, 14, .0010)
with ici(T(.198, .592, .757), Rz(-9)):
    boite('chassis', (0, .092, .010), (.062, .070, .020), .006); boite('neon_doux', (0, .0565, .006), (.040, .001, .0025))
    if not SANS_TELEPHONE:
      with ici(T(0, 0, .003), Rx(-70)):
        boite('alu', (0, .0048, .080), (.0772, .0072, .1612), .0034); boite('noir', (0, .0044, .080), (.0750, .0086, .1590), .0036); ecran('telephone', (0, -.0003, .080), .0700, .1520)
        boite('alu', (.0389, .0048, .108), (.0010, .003, .016))
with ici(T(.350, .665, .757), Rz(-12)):
    boite('postit', (0, 0, .006), (.076, .076, .012))
    with ici(T(0, 0, .0123), Rx(-90)):
        for i, ligne in enumerate(('1. Rappeler', '2. Le code', '3. Un café')): texte(ligne, .0115, (0, 0, .020 - i * .019), 'c_noir')
    rond('c_rouge', (.052, -.045, .0036), (.060, .042, .0036), .0036, 6); rond('papier', (.060, .042, .0036), (.061, .053, .0036), .0036, 6, .0006)
with ici(T(.68, .53, .754), Rz(-24)):
    boite('chassis', (0, 0, .007), (.15, .21, .014), .002); boite('papier', (0, 0, .0145), (.142, .202, .002)); rond('alu', (-.03, -.07, .019), (.05, .06, .019), .0035, 10)
    for i in range(9): boite('c_bleu', (-.008, .075 - i * .017, .0158), (.10 - .02 * (i % 3), .0012, .0004))
with ici(T(-1.02, .95, .753)):
    rond('alu', (0, 0, 0), (0, 0, .014), .075, 40); rond('alu', (0, 0, .01), (.02, -.02, .36), .006); rond('alu', (.02, -.02, .36), (.17, -.13, .44), .006)
    rond('chassis', (.17, -.13, .455), (.205, -.156, .40), .022, 32, .062); rond('chaud', (.203, -.1545, .403), (.2035, -.155, .4022), .05, 32)
with ici(T(1.0, .92, .753)):
    rond('chassis', (0, 0, 0), (0, 0, .10), .055, 32, .07); rond('cafe', (0, 0, .1), (0, 0, .101), .066, 32)
    for i in range(46):
        a, e, l = rng.random() * 6.283, .35 + rng.random() * .9, .12 + rng.random() * .12
        d, w = Vector((math.cos(a) * math.cos(e), math.sin(a) * math.cos(e), math.sin(e))), Vector((-math.sin(a), math.cos(a), 0)) * .012
        b, m, f = Vector((0, 0, .1)), Vector((0, 0, .1)) + d * l * .6 + Vector((0, 0, .02)), Vector((0, 0, .1)) + d * l
        ajouter('feuille', [b, m - w, f, m + w], [(0, 1, 2), (0, 2, 3)])

# ------------------------------------------------------------------ derrière et sur les côtés
with ici(T(0, ARRIERE, 0), Rz(180)):
    for i in range(-5, 6): boite('panneau', (i * .59, -.012, 1.5), (.575, .024, 2.9), .006)
    for q in (-1.9, 1.5, 2.1):
        if q > 0:
            with ici(T(q, -1.02)): baie(int(q * 10) + 3, False)
    for q in (-1, 1): boite('neon', (q * 1.16, -.045, 1.5), (.012, .012, 2.3))
    texte('DÉPANO', .46, (0, -.05, 1.95), 'enseigne', .012); boite('neon', (0, -.045, 1.55), (1.9, .012, .012))
    with ici(T(-2.1, -.03)):
        boite('chassis', (0, 0, 1.05), (1.0, .06, 2.1), .01); boite('facade', (0, -.03, 1.03), (.88, .02, 2.02), .008); boite('alu', (.36, -.075, 1.02), (.022, .03, .34), .008)
        boite('sortie', (0, -.045, 2.24), (.34, .01, .12)); texte('SORTIE', .075, (0, -.053, 2.235), 'noir')
for s in (-1, 1):
    with ici(T(s * COTE, -.9), Rz(-90 * s)):
        for i in range(-3, 4): boite('panneau', (i * .59, -.012, 1.5), (.575, .024, 2.9), .006)
        boite('neon', (0, -.03, .10), (4.1, .012, .012))
        if s < 0:
            for q in (-.62, .62): boite('noir', (q, -.05, 1.62), (1.14, .05, .66), .006); ecran('gauche' if q < 0 else 'droite', (q, -.0765, 1.62), 1.10, .619)
        else:
            for k in (-.95, -.33, .29):   # armoires électriques
                boite('facade', (k, -.14, 1.0), (.58, .26, 2.0), .01); boite('noir', (k, -.273, 1.5), (.26, .006, .16)); boite('neon_doux', (k, -.277, 1.52), (.20, .002, .05))
                for i in range(5): boite('port', (k, -.272, .3 + i * .05), (.4, .004, .018)); point((k - .1 + i * .05, -.277, 1.36), (VERT, VERT, CYAN, VERT, ORANGE)[i], 2, i * .2, .006)
            rond('rouge', (1.1, -.12, .25), (1.1, -.12, .75), .075, 32); rond('noir', (1.1, -.12, .75), (1.1, -.12, .83), .03, 16)

# ------------------------------------------------------------------ maillages
for mat, (V, F, Uv, S) in lots.items():
    d = bpy.data.meshes.new(mat)
    d.from_pydata(V, [], F)
    d.uv_layers.new(name='a').data.foreach_set('uv', np.array(Uv, np.float32).ravel())
    d.polygons.foreach_set('use_smooth', S)
    d.materials.append(matiere(mat))
    o = bpy.data.objects.new(mat, d)
    sc.collection.objects.link(o)
print('FACES', sum(len(l[1]) for l in lots.values()), 'POINTS', len(points), flush=True)


def lampe(type_, p, vers, energie, couleur, **k):
    l = bpy.data.lights.new('l', type_)
    l.energy, l.color = energie, couleur
    for a, b in k.items(): setattr(l, a, b)
    o = bpy.data.objects.new('l', l)
    o.location, o.rotation_euler = p, (Vector(vers) - Vector(p)).to_track_quat('-Z', 'Y').to_euler()
    o.visible_camera = o.visible_glossy = False
    sc.collection.objects.link(o)


lampe('AREA', (0, 4.2, H - .1), (0, 4.2, 0), 60, (.55, .82, 1), shape='RECTANGLE', size=.5, size_y=5.5)
lampe('AREA', (0, .2, H - .1), (0, .6, .7), 26, (.6, .85, 1), shape='RECTANGLE', size=2.4, size_y=1.4)
lampe('AREA', (0, -1.6, H - .1), (0, -2.4, 1.2), 75, (.5, .8, 1), shape='RECTANGLE', size=3, size_y=1)
lampe('AREA', tuple(centre - Vector((0, .03, 0))), tuple(OEIL), 3.2, (.75, .9, 1), shape='RECTANGLE', size=LARGEUR, size_y=.3)   # lueur de l'écran du PC
w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True; w.node_tree.nodes['Background'].inputs[0].default_value = (.002, .004, .007, 1)

# ------------------------------------------------------------------ rendu
os.makedirs(SORTIE, exist_ok=True)
sc.render.engine = 'CYCLES'
cy = sc.cycles
cy.device, cy.use_denoising, cy.denoiser, cy.max_bounces, cy.sample_clamp_indirect = 'CPU', True, 'OPENIMAGEDENOISE', 6, 4
cy.samples, cy.use_adaptive_sampling, cy.adaptive_threshold = (24, True, .06) if APERCU else (40, True, .04)
cy.caustics_reflective = cy.caustics_refractive = False
sc.render.threads_mode, sc.render.threads = 'FIXED', 12
sc.view_settings.view_transform, sc.view_settings.look, sc.view_settings.exposure = 'AgX', 'AgX - Medium High Contrast', .35
sc.render.image_settings.file_format = 'PNG'
cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); sc.collection.objects.link(cam); sc.camera = cam
cam.data.clip_start = .01
# Repère de l'aidant : X à droite, Y en haut, Z vers l'arrière, incliné vers l'écran du PC.
BASE = Matrix.Rotation(math.radians(90) - INCLINAISON, 4, 'X')
FACES_CUBE = dict(avant=(ID := Matrix.Identity(4), 2880), gauche=(Ry(90), 1280), droite=(Ry(-90), 1280), haut=(Rx(90), 1280), bas=(Rx(-90), 1280), arriere=(Ry(180), 1024))


def rendre(nom, m, l, h, champ):
    t = time.time()
    cam.matrix_world = Matrix.Translation(OEIL) @ BASE @ m
    cam.data.sensor_fit, cam.data.angle = 'VERTICAL', math.radians(champ)
    sc.render.resolution_x, sc.render.resolution_y, sc.render.filepath = l, h, os.path.join(SORTIE, nom + '.png')
    bpy.ops.render.render(write_still=True)
    print('RENDU', nom, round(time.time() - t), 's', flush=True)


ZONES = dict(sans_telephone=(.5417, .6424, .7292, .8507), telephone=(.5417, .6424, .7292, .8507), ecran_droit=(.715, .39, 1., .70))   # gauche, haut, droite et bas, en parts de l'image
for nom in set(ZONES) & set(sys.argv):
    x0, y0, x1, y1 = ZONES[nom]
    sc.render.use_border, sc.render.use_crop_to_border = True, True
    sc.render.border_min_x, sc.render.border_max_x, sc.render.border_min_y, sc.render.border_max_y = x0, x1, 1 - y1, 1 - y0
    rendre(nom, *FACES_CUBE['avant'][:1], 2880, 2880, 90)
    sys.exit()
if APERCU:
    if 'tour' not in sys.argv: rendre('apercu', ID, 1080, 2000, 69)
    else:
        for i, a in enumerate((60, -60, 180)): rendre(f'tour{i}', Rx(INCLINAISON * 57.3) @ Ry(a), 560, 560, 85)
else:
    seules = [a for a in sys.argv if a in FACES_CUBE]
    for nom, (m, n) in FACES_CUBE.items():
        if not seules or nom in seules: rendre(nom, m, n, n, 90)

# ------------------------------------------------------------------ points visibles depuis l'aidant, dans son repère
bpy.context.view_layer.update()
graphe, inverse, garde = bpy.context.evaluated_depsgraph_get(), BASE.to_3x3().inverted(), []
for p, couleur, genre, phase, taille in points:
    d = p - OEIL
    l = d.length
    touche, ou, *_ = sc.ray_cast(graphe, OEIL, d.normalized())
    if touche and (ou - OEIL).length < l - (.03 if genre == 3 else .006): continue
    v = inverse @ d.normalized()
    garde.append(struct.pack('<hhhBBHH', *(round(c * 32767) for c in v), couleur, genre, round(phase * 1000) % 65536, min(65535, round(taille / l * 1e6))))
with open(os.path.join(SORTIE, 'points.bin'), 'wb') as f: f.write(b''.join(garde))
print('VISIBLES', len(garde))
