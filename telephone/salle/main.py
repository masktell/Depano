"""Main d'homme articulée, bâtie avec les données libres (CC0) de MakeHuman : corps, morphologies, squelette et peau.
Mètres. La main est la droite."""
import gzip
import json
import math
import os

import bpy
import numpy as np
from mathutils import Matrix, Vector

DOIGTS = range(1, 6)   # 1 : pouce
RAYON = {1: (.0125, .0115, .0095), 2: (.0100, .0088, .0075), 3: (.0102, .0090, .0076), 4: (.0098, .0085, .0072), 5: (.0088, .0076, .0066)}   # demi-épaisseur des phalanges

# Par doigt : milieu et demi-longueur, en parts de la dernière phalange, demi-largeur et décalage, en parts du doigt,
# puis pente et départ de la limite vers l'avant du doigt, là où le bout s'arrondit.
ONGLE = {1: (.765, .240, .66, 0., .93, -.24), 2: (.755, .240, .76, 0., .93, -.24), 3: (.755, .240, .76, 0., .93, -.24), 4: (.765, .25, .70, 0., 3, .3), 5: (.765, .25, .70, 0., 3, .3)}
ONGLE_POUCE = -37   # degrés autour du doigt, d'après le maillage


class Main:
    def __init__(self, donnees, peau, reserve):
        """reserve : fichier .blend où la main est gardée, car la bâtir prend une demi-minute."""
        if not os.path.exists(reserve):
            self.lire(donnees)
            self.ossature()
            self.maillage(donnees)
            self.peau(peau)
            self.manche()
            repere = {f'joint-r-finger-{d}-{i}': tuple(self.repere(f'joint-r-finger-{d}-{i}')) for d in DOIGTS for i in range(1, 5)}
            self.os['mesures'] = json.dumps(dict(repere=repere, avant=tuple(self.avant), pouce=tuple(self.pouce), paume=tuple(self.paume), poignet=tuple(self.poignet), flexion={d: tuple(v) for d, v in self.flexion.items()}))
            bpy.data.libraries.write(reserve, {self.os, *self.os.children}, compress=False)
            for o in (*self.os.children, self.os): bpy.data.objects.remove(o)
        with bpy.data.libraries.load(reserve) as (source, ici): ici.objects = source.objects
        for o in ici.objects: bpy.context.scene.collection.objects.link(o)
        self.os = next(o for o in ici.objects if o.type == 'ARMATURE')
        m = json.loads(self.os['mesures'])
        self.reperes = {k: Vector(v) for k, v in m['repere'].items()}
        self.avant, self.pouce, self.paume, self.poignet = (Vector(m[k]) for k in ('avant', 'pouce', 'paume', 'poignet'))
        self.flexion = {int(k): Vector(v) for k, v in m['flexion'].items()}

    # -------------------------------------------------------------- données
    def lire(self, donnees):
        V, UV, F, FU, groupe, self.reperes = [], [], [], [], '', {}
        with open(os.path.join(donnees, '3dobjs/base.obj')) as f:
            for ligne in f:
                m = ligne.split()
                if not m: continue
                if m[0] == 'v': V.append([float(x) for x in m[1:4]])
                elif m[0] == 'vt': UV.append([float(x) for x in m[1:3]])
                elif m[0] == 'g': groupe = m[1]
                elif m[0] == 'f':
                    c = [p.split('/') for p in m[1:]]
                    s = [int(p[0]) - 1 for p in c]
                    if groupe == 'body': F.append(s); FU.append([int(p[1]) - 1 for p in c])
                    elif groupe.startswith('joint-'): self.reperes.setdefault(groupe, set()).update(s)
        V = np.array(V)
        for nom, part in (('macrodetails/caucasian-male-young', 1), ('macrodetails/universal-male-young-averagemuscle-averageweight', .45),
                          ('macrodetails/universal-male-young-maxmuscle-averageweight', .55), ('hands/r-hand-fingers-diameter-incr', .55), ('hands/measure-wrist-circ-incr', .35)):
            with gzip.open(os.path.join(donnees, 'targets', nom + '.target.gz'), 'rt') as f:
                for ligne in f:
                    m = ligne.split()
                    if len(m) == 4 and m[0].isdigit(): V[int(m[0])] += part * np.array([float(x) for x in m[1:]])
        self.V = np.stack([V[:, 0], -V[:, 2], V[:, 1]], 1) * .1
        self.F, self.FU, self.UV = F, FU, np.array(UV)

    def repere(self, nom):
        r = self.reperes[nom]
        return r if isinstance(r, Vector) else Vector(self.V[sorted(r)].mean(0))

    # -------------------------------------------------------------- squelette
    def ossature(self):
        a = bpy.data.armatures.new('os')
        self.os = bpy.data.objects.new('os', a)
        bpy.context.scene.collection.objects.link(self.os)
        bpy.context.view_layer.objects.active = self.os
        bpy.ops.object.mode_set(mode='EDIT')
        poignet, coude = self.repere('joint-r-hand'), self.repere('joint-r-elbow')
        mcp = {d: self.repere(f'joint-r-finger-{d}-1') for d in DOIGTS}
        # Repère de la main : vers les doigts, vers le pouce, et vers la paume.
        self.avant = (mcp[3] - poignet).normalized()
        cote = mcp[2] - mcp[5]
        self.pouce = (cote - self.avant * cote.dot(self.avant)).normalized()
        self.paume = self.pouce.cross(self.avant).normalized()   # main droite
        self.poignet = poignet

        def os_(nom, a_, b_, parent=None):
            o = a.edit_bones.new(nom)
            o.head, o.tail = a_, b_
            if parent: o.parent = a.edit_bones[parent]
        os_('main', poignet, mcp[3])
        os_('bras2', poignet, poignet.lerp(coude, .5), 'main')
        os_('bras', poignet.lerp(coude, .5), coude, 'bras2')
        for d in DOIGTS:
            p = [self.repere(f'joint-r-finger-{d}-{i}') for i in range(1, 5)]
            for i in range(3): os_(f'd{d}{i + 1}', p[i], p[i + 1], 'main' if i == 0 else f'd{d}{i}')
        bpy.ops.object.mode_set(mode='OBJECT')
        self.flexion = {}   # axe de flexion de chaque doigt, au repos
        for d in DOIGTS:
            u = (self.repere(f'joint-r-finger-{d}-4') - mcp[d]).normalized()
            n = self.paume if d > 1 else (self.paume * .35 - self.pouce * .94).normalized()
            self.flexion[d] = u.cross(n).normalized()

    # -------------------------------------------------------------- maillage
    def maillage(self, donnees):
        with open(os.path.join(donnees, 'rigs/standard/weights.default.json')) as f: poids = json.load(f)['weights']
        noms = {'lowerarm01.R': 'bras', 'lowerarm02.R': 'bras2', 'wrist.R': 'main', **{f'metacarpal{i}.R': 'main' for i in range(1, 5)},
                **{f'finger{d}-{i}.R': f'd{d}{i}' for d in DOIGTS for i in range(1, 4)}}
        P = {}
        for source, nom in noms.items():
            for v, w in poids[source]: P.setdefault(v, {}); P[v][nom] = P[v].get(nom, 0) + w
        garde = {v for v, w in P.items() if sum(w.values()) > .5}
        faces = [i for i, f in enumerate(self.F) if all(v in garde for v in f)]
        utiles = sorted({v for i in faces for v in self.F[i]})
        rang = {v: i for i, v in enumerate(utiles)}
        m = bpy.data.meshes.new('main')
        m.from_pydata([tuple(self.V[v]) for v in utiles], [], [[rang[v] for v in self.F[i]] for i in faces])
        m.uv_layers.new(name='a').data.foreach_set('uv', np.array([self.UV[u] for i in faces for u in self.FU[i]], np.float32).ravel())
        m.polygons.foreach_set('use_smooth', [True] * len(faces))
        self.objet = o = bpy.data.objects.new('main', m)
        bpy.context.scene.collection.objects.link(o)
        o.parent = self.os
        for nom in set(noms.values()): o.vertex_groups.new(name=nom)
        for v in utiles:
            t = sum(P[v].values())
            for nom, w in P[v].items(): o.vertex_groups[nom].add([rang[v]], w / t, 'REPLACE')
        self.relief(o)
        s = o.modifiers.new('os', 'ARMATURE'); s.object = self.os; s.use_deform_preserve_volume = True
        s = o.modifiers.new('lisse', 'SUBSURF'); s.levels = s.render_levels = 1

    def local(self, p):
        """Place dans la main au repos : côté opposé au pouce, avant, dos."""
        q = Vector(p) - self.poignet
        return np.array((-q.dot(self.pouce), q.dot(self.avant), -q.dot(self.paume)))

    def relief(self, o):
        """Affine le maillage, puis ajoute tendons, veines et articulations. Garde pour la matière la place au repos et des masques."""
        s = o.modifiers.new('fin', 'SUBSURF'); s.levels = s.render_levels = 3
        bpy.context.view_layer.update()
        fin = bpy.data.meshes.new_from_object(o.evaluated_get(bpy.context.evaluated_depsgraph_get()), preserve_all_data_layers=True, depsgraph=bpy.context.evaluated_depsgraph_get())
        o.modifiers.remove(s); o.data = fin
        n = len(fin.vertices)
        C, N = np.empty(n * 3, np.float32), np.empty(n * 3, np.float32)
        fin.vertices.foreach_get('co', C); fin.vertices.foreach_get('normal', N)
        C, N = C.reshape(-1, 3), N.reshape(-1, 3)
        axes = np.array((-self.pouce, self.avant, -self.paume))
        L = (C - np.array(self.poignet)) @ axes.T
        dos = np.clip((N @ axes.T)[:, 2] * 1.6, 0, 1)
        lisse = lambda a, b, x: (lambda t: t * t * (3 - 2 * t))(np.clip((x - a) / (b - a), 0, 1))

        def ligne(P, k=14):   # distance, sur le dos de la main, à une ligne souple ; et place le long de cette ligne
            P = np.array(P); t = np.linspace(0, 1, k * (len(P) - 1) + 1) * (len(P) - 1)
            i = np.clip(t.astype(int), 0, len(P) - 2); u = (t - i)[:, None]
            a, b = P[np.maximum(i - 1, 0)], P[np.minimum(i + 2, len(P) - 1)]
            Q = .5 * (2 * P[i] + (P[i + 1] - a) * u + (2 * a - 5 * P[i] + 4 * P[i + 1] - b) * u ** 2 + (3 * P[i] - a - 3 * P[i + 1] + b) * u ** 3)
            d = np.full(n, 9.); ou = np.zeros(n)
            for j, q in enumerate(Q):
                e = np.hypot(L[:, 0] - q[0], L[:, 1] - q[1]); m = e < d; d[m], ou[m] = e[m], j / (len(Q) - 1)
            return d, ou
        h, veines = np.zeros(n), np.zeros(n)
        J = {d: [self.local(self.repere(f'joint-r-finger-{d}-{i}')) for i in range(1, 5)] for d in DOIGTS}
        for d in range(2, 6):
            k = J[d][0]
            e, t = ligne([(k[0] * .35, .012), (k[0] * .72, k[1] * .55), (k[0], k[1] - .006)])
            h += .0013 * np.exp(-(e / .0030) ** 2) * lisse(0, .35, t) * dos                       # tendon
            e = np.linalg.norm(L[:, :2] - k[:2], axis=1); h += .0016 * np.exp(-(e / .0075) ** 2) * dos   # articulation
        for a, b in ((2, 3), (3, 4), (4, 5)):   # creux entre les métacarpes
            m = (J[a][0] + J[b][0]) / 2; e, t = ligne([(m[0] * .7, m[1] * .5), (m[0] * .95, m[1] - .004)]); h -= .0010 * np.exp(-(e / .0050) ** 2) * dos
        x2, x3, x4, x5, y3 = J[2][0][0], J[3][0][0], J[4][0][0], J[5][0][0], J[3][0][1]
        for P, l, f in (([(x5 * .5, -.05), (x5 * .62, .0), (x5 * .55, y3 * .35), ((x4 + x5) / 2, y3 * .70), ((x4 + x5) / 2 * 1.02, y3 * .93)], .0018, 1.),
                        ([(x5 * .58, y3 * .26), (x4 * .7, y3 * .46), ((x3 + x4) / 2, y3 * .74), ((x3 + x4) / 2, y3 * .95)], .0016, .85),
                        ([(x4 * .72, y3 * .46), (x3, y3 * .52), ((x2 + x3) / 2, y3 * .66), ((x2 + x3) / 2 * 1.05, y3 * .9)], .0014, .7),
                        ([(x2 * .9, -.045), (x2 * 1.05, .0), (x2 * 1.0, y3 * .30), (x2 * .72, y3 * .5), ((x2 + x3) / 2, y3 * .64)], .0018, .9)):
            e, t = ligne(P); g = np.exp(-(e / l) ** 2) * dos * f; h += .0011 * g; veines = np.maximum(veines, np.exp(-(e / (l * 1.5)) ** 2) * dos * f)
        # Plis des phalanges : place le long de chaque doigt, comptée depuis les articulations.
        plis, rouge, ongle = np.zeros(n), np.zeros(n), np.tile(np.array((9., 9., 0.)), (n, 1))
        PLIS = ((-.0050, .00035, 500), (-.0028, .00055, 420), (-.0010, .00075, 360), (.0009, .00065, 450), (.0029, .00055, 380), (.0052, .00030, 520))
        G = {g.index: g.name for g in o.vertex_groups}
        poids = np.zeros((n, 6))
        for v in fin.vertices:
            for g in v.groups:
                nom = G[g.group]
                if nom[0] == 'd': poids[v.index, int(nom[1])] += g.weight
        D3 = C
        for d in DOIGTS:
            p = [np.array(self.repere(f'joint-r-finger-{d}-{i}')) for i in range(1, 5)]
            haut = -np.array(self.paume) if d > 1 else np.array(self.pouce) * .75 - np.array(self.paume) * .66
            face = np.clip((N @ haut) * 1.5, 0, 1)
            for i, largeur in ((1, .0085), (2, .0055)):
                u = p[i + 1] - p[i - 1]; u /= np.linalg.norm(u)
                s_ = (D3 - p[i]) @ u + (.0016 if i == 1 else .001)
                t_ = (D3 - p[i]) @ np.cross(u, haut)
                z = np.exp(-(s_ / largeur) ** 2) * poids[:, d] * face
                h += z * ((.0009 if i == 1 else .0003) - sum(p_ * np.exp(-((s_ - o_ - .0007 * np.sin(t_ * w_ + d * 1.7 + o_ * 900)) / .00042) ** 2) * (.55 + .45 * np.sin(t_ * w_ * .7 + d + o_ * 2000)) for o_, p_, w_ in PLIS)); plis = np.maximum(plis, z)
            u = p[3] - p[2]; l = np.linalg.norm(u); s_ = (D3 - p[2]) @ (u / l) / l
            rouge = np.maximum(rouge, lisse(.35, 1.0, s_) * poids[:, d])
            # Ongle : place le long et en travers de la plaque, de -1 à 1. La matière en dessine le contour, plus finement que le maillage.
            u /= l; dessus, (milieu, longueur, large, ecart, pente, depart) = haut, ONGLE[d]
            if d == 1: dessus = Matrix.Rotation(math.radians(ONGLE_POUCE), 3, Vector(u)) @ Vector(haut); dessus = np.array(dessus)
            cote = np.cross(u, dessus); cote /= np.linalg.norm(cote); dessus = np.cross(cote, u)
            travers = (D3 - p[2]) @ cote
            demi = np.percentile(np.abs(travers[(poids[:, d] > .9) & (s_ > .5)]), 97)
            devant = np.clip((N @ dessus) * pente + depart, 0, 1) * (poids[:, d] > .5)
            m = poids[:, d] > .5
            ongle[m] = np.stack([(s_ - milieu) / longueur, travers / demi / large - ecart, devant], 1)[m]
        rouge = np.maximum(rouge, plis * .7)
        for d in range(2, 6): rouge = np.maximum(rouge, .75 * np.exp(-(np.linalg.norm(L[:, :2] - J[d][0][:2], axis=1) / .009) ** 2) * dos)
        fin.vertices.foreach_set('co', (C + N * h[:, None].astype(np.float32)).ravel()); fin.update()
        a = fin.attributes.new('repos', 'FLOAT_VECTOR', 'POINT'); a.data.foreach_set('vector', L.astype(np.float32).ravel())
        a = fin.attributes.new('ongle', 'FLOAT_VECTOR', 'POINT'); a.data.foreach_set('vector', ongle.astype(np.float32).ravel())
        a = fin.attributes.new('masques', 'FLOAT_VECTOR', 'POINT'); a.data.foreach_set('vector', np.stack([veines, rouge, dos], 1).astype(np.float32).ravel())

    def peau(self, image):
        m = bpy.data.materials.new('peau'); m.use_nodes = True
        n, l = m.node_tree.nodes, m.node_tree.links
        b = n['Principled BSDF']
        def noeud(genre, entrees=(), **reglages):
            x = n.new('ShaderNode' + genre)
            for k, v in reglages.items(): setattr(x, k, v)
            for k, v in dict(entrees).items():
                if hasattr(v, 'node'): l.new(v, x.inputs[k])
                else: x.inputs[k].default_value = v
            return x
        teinte = lambda a, b_, part, mode='MIX': noeud('Mix', {0: part, 6: a, 7: b_}, data_type='RGBA', blend_type=mode).outputs[2]
        fois = lambda a, k: noeud('Math', {0: a, 1: k}, operation='MULTIPLY').outputs[0]
        i = noeud('TexImage', interpolation='Cubic'); i.image = bpy.data.images.load(image)
        repos, masques = noeud('Attribute', attribute_name='repos').outputs['Vector'], noeud('SeparateXYZ', {0: noeud('Attribute', attribute_name='masques').outputs['Vector']}).outputs
        # Teint : marbrures, bouts des doigts et articulations plus rouges, veines plus froides, taches discrètes.
        c = teinte(i.outputs[0], (.62, .46, .36, 1), 1., 'MULTIPLY')
        marbre = noeud('TexNoise', {'Vector': repos, 'Scale': 95, 'Detail': 5}).outputs[0]
        c = teinte(c, (.86, .42, .30, 1), fois(noeud('MapRange', {0: marbre, 1: .42, 2: .75}).outputs[0], .30), 'MIX')
        c = teinte(c, (.80, .30, .22, 1), fois(masques[1], .34)); c = teinte(c, (.30, .34, .36, 1), fois(masques[0], .22))
        tache = noeud('MapRange', {0: noeud('TexNoise', {'Vector': repos, 'Scale': 520, 'Detail': 2}).outputs[0], 1: .66, 2: .74}).outputs[0]
        c = teinte(c, (.33, .17, .10, 1), fois(tache, .30))
        calcul = lambda op, *v: noeud('Math', dict(enumerate(v)), operation=op).outputs[0]
        passe = lambda v, a, b, c=0., d=1.: noeud('MapRange', {0: v, 1: a, 2: b, 3: c, 4: d}, interpolation_type='SMOOTHSTEP').outputs[0]
        long, travers, devant = noeud('SeparateXYZ', {0: noeud('Attribute', attribute_name='ongle').outputs['Vector']}).outputs
        carre = lambda v: calcul('MULTIPLY', v, v)
        bord = calcul('POWER', calcul('ADD', calcul('POWER', calcul('ABSOLUTE', long), 2.4), calcul('POWER', calcul('ABSOLUTE', travers), 2.4)), 1 / 2.4)
        ongle = calcul('MULTIPLY', passe(bord, .96, 1.0, 1., 0.), passe(devant, .02, .15))
        sillon = calcul('MULTIPLY', calcul('MULTIPLY', passe(bord, .95, 1.01), passe(bord, 1.02, 1.12, 1., 0.)), passe(devant, .02, .15))
        lunule = passe(calcul('ADD', carre(calcul('DIVIDE', calcul('ADD', long, 1.0), .42)), carre(calcul('DIVIDE', travers, .55))), .75, 1.1, 1., 0.)
        libre = passe(calcul('ADD', long, calcul('MULTIPLY', carre(travers), .16)), .70, .76)
        rose = teinte((.70, .37, .29, 1), (.80, .55, .46, 1), fois(lunule, .38)); rose = teinte(rose, (.80, .70, .57, 1), fois(libre, .70))
        c = teinte(c, rose, fois(ongle, .92)); c = teinte(c, (.36, .13, .09, 1), fois(sillon, .60))
        l.new(c, b.inputs['Base Color'])
        b.inputs['Subsurface Weight'].default_value = .16
        b.inputs['Subsurface Radius'].default_value = (1, .30, .14)
        b.inputs['Subsurface Scale'].default_value = .0045
        b.inputs['Specular IOR Level'].default_value = .45
        rugosite = noeud('MapRange', {0: marbre, 1: .3, 2: .7, 3: .42, 4: .56}).outputs[0]
        l.new(noeud('Mix', {0: ongle, 2: rugosite, 3: .20}).outputs[0], b.inputs['Roughness'])
        grain = noeud('Math', {0: 1., 1: ongle}, operation='SUBTRACT').outputs[0]
        # Grain : plis de l'image, réseau croisé de la peau, puis pores.
        relief = noeud('Bump', {'Distance': .0012, 'Strength': .5, 'Height': noeud('RGBToBW', {0: i.outputs[0]}).outputs[0]}).outputs[0]
        for echelle, hauteur, force, etire in ((520, .00011, .45, (1, .55, 1)), (1150, .00009, .5, (.7, 1, 1)), (2600, .00005, .5, (1, 1, 1))):
            v = noeud('TexVoronoi', {'Vector': noeud('Mapping', {'Vector': repos, 'Scale': etire}).outputs[0], 'Scale': echelle}, feature='DISTANCE_TO_EDGE').outputs[0]
            relief = noeud('Bump', {'Distance': hauteur, 'Strength': fois(grain, force), 'Height': noeud('MapRange', {0: v, 1: 0, 2: .16}).outputs[0], 'Normal': relief}).outputs[0]
        # Ongle : plaque à peine striée, bordée d'un repli de peau.
        strie = noeud('TexNoise', {'Vector': noeud('CombineXYZ', {0: calcul('MULTIPLY', travers, 14.), 1: calcul('MULTIPLY', long, .5)}).outputs[0], 'Scale': 1.}).outputs[0]
        relief = noeud('Bump', {'Distance': .00004, 'Strength': fois(ongle, .5), 'Height': strie, 'Normal': relief}).outputs[0]
        repli = calcul('MULTIPLY', calcul('MULTIPLY', passe(bord, .99, 1.10), passe(bord, 1.12, 1.45, 1., 0.)), passe(devant, .02, .3))
        hauteur = calcul('ADD', fois(repli, 1.0), fois(ongle, .55))
        relief = noeud('Bump', {'Distance': .00045, 'Strength': .9, 'Height': hauteur, 'Normal': relief}).outputs[0]
        l.new(relief, b.inputs['Normal'])
        self.objet.data.materials.clear(); self.objet.data.materials.append(m)

    def manche(self):
        """Manche de chemise : l'avant-bras élargi, avec ses plis et un revers."""
        import bmesh
        o = self.objet.copy(); o.data = self.objet.data.copy(); o.name = 'manche'; o.parent = self.os
        bpy.context.scene.collection.objects.link(o)
        b = bmesh.new(); b.from_mesh(o.data)
        rang = b.verts.layers.float_vector['repos']
        bmesh.ops.delete(b, geom=[v for v in b.verts if v[rang].y > -.050], context='VERTS')
        b.normal_update()
        for v in b.verts:
            x, y, z = v[rang]; a = math.atan2(z, x); r = -.050 - y
            pli = .0022 * math.sin(y * 210 + 2.1 * math.sin(a * 2 + 1) + 1.3 * math.sin(a * 3)) + .0014 * math.sin(y * 390 + a * 3)
            v.co += v.normal * (.0075 + (.0012 if r < .052 else -.0005 + pli * min(1, (r - .052) / .03)) + .05 * max(0, r - .05))
        b.to_mesh(o.data); b.free()
        e = o.modifiers.new('tissu', 'SOLIDIFY'); e.thickness, e.offset = .0018, -1
        m = bpy.data.materials.new('chemise'); m.use_nodes = True
        n, l = m.node_tree.nodes, m.node_tree.links; p = n['Principled BSDF']
        p.inputs['Base Color'].default_value = (.020, .034, .062, 1); p.inputs['Roughness'].default_value = .85
        p.inputs['Sheen Weight'].default_value, p.inputs['Sheen Roughness'].default_value = .35, .4
        c = n.new('ShaderNodeAttribute'); c.attribute_name = 'repos'
        t = n.new('ShaderNodeTexWave'); t.inputs['Scale'].default_value, t.inputs['Distortion'].default_value = 520, .4; t.bands_direction = 'DIAGONAL'
        u = n.new('ShaderNodeBump'); u.inputs['Distance'].default_value, u.inputs['Strength'].default_value = .0003, .5
        l.new(c.outputs['Vector'], t.inputs['Vector']); l.new(t.outputs[0], u.inputs['Height']); l.new(u.outputs[0], p.inputs['Normal'])
        o.data.materials.clear(); o.data.materials.append(m)

    # -------------------------------------------------------------- pose
    def poser(self, matrice, doigts, poignet=(0, 0)):
        """matrice : place de la main, dont l'origine est le poignet et les axes (côté opposé au pouce, avant, dos).
        doigts : {doigt: (flexion 1, flexion 2, flexion 3, écart)} en degrés. poignet : flexion et inclinaison de l'avant-bras par rapport à la main."""
        repos = Matrix.Translation(self.poignet) @ Matrix((-self.pouce, self.avant, -self.paume)).transposed().to_4x4()
        self.os.matrix_world = matrice @ repos.inverted()

        def tourner(nom, *rotations):   # (axe du repos, degrés)
            p = self.os.pose.bones[nom]
            r = p.bone.matrix_local.to_3x3().inverted()
            q = Matrix.Identity(3)
            for axe, a in rotations: q = q @ Matrix.Rotation(math.radians(a), 3, r @ axe)
            p.rotation_mode = 'QUATERNION'
            p.rotation_quaternion = q.to_quaternion()
        for d, (a, b, c, e) in doigts.items():
            tourner(f'd{d}1', (self.paume, e), (self.flexion[d], a)); tourner(f'd{d}2', (self.flexion[d], b)); tourner(f'd{d}3', (self.flexion[d], c))
        for nom, part in (('bras2', .8), ('bras', .2)): tourner(nom, (self.pouce, poignet[0] * part), (self.paume, poignet[1] * part))

    # -------------------------------------------------------------- prise
    def phalanges(self, d, angles):
        """Points de l'axe du doigt d, dans le repère de la main, pour ces angles."""
        p = [Vector(self.local(self.repere(f'joint-r-finger-{d}-{i}'))) for i in range(1, 5)] if d not in self.__dict__.setdefault('_p', {}) else self._p[d]
        self._p[d] = p
        v = lambda x: Vector((-x.dot(self.pouce), x.dot(self.avant), -x.dot(self.paume)))
        f, n = v(self.flexion[d]), v(self.paume)
        a, b, c, e = (math.radians(x) for x in angles)
        r = Matrix.Rotation(e, 3, n) @ Matrix.Rotation(a, 3, f)
        q = [p[0], p[0] + r @ (p[1] - p[0])]
        r = r @ Matrix.Rotation(b, 3, f); q.append(q[1] + r @ (p[2] - p[1]))
        r = r @ Matrix.Rotation(c, 3, f); q.append(q[2] + r @ (p[3] - p[2]))
        return q

    def serrer(self, matrice, boite, vises, depart, derriere=True):
        """Angles des doigts qui touchent une boîte (demi-dimensions, centrée) sans la traverser.
        matrice : place de la main par rapport à la boîte. vises : {doigt: point visé par le bout, ou None}."""
        rayon = RAYON

        def ecart(p, d):
            if derriere and d > 1 and not (vises.get(d) and vises[d][2] > 0): return -p.z - boite[2]   # ces doigts restent derrière
            q = [abs(p[i]) - boite[i] for i in range(3)]
            return math.sqrt(sum(max(x, 0) ** 2 for x in q)) + min(max(q), 0)

        def cout(d, x):
            P, t = [matrice @ p for p in self.phalanges(d, x)], 0
            for i in range(3):
                for k in (0, .25, .5, .75, 1): t += 60 * min(0, ecart(P[i].lerp(P[i + 1], k), d) - rayon[d][i]) ** 2
            t += 4 * (ecart(P[2].lerp(P[3], .75), d) - rayon[d][2]) ** 2
            if vises.get(d): t += (P[3] - Vector(vises[d])).length_squared
            lim = ((-15, 80), (0, 100), (0, 65), (-16, 16)) if d > 1 else ((-35, 40), (-5, 45), (-10, 40), (-40, 40))
            t += sum((max(0, a - v) + max(0, v - b)) ** 2 for v, (a, b) in zip(x, lim)) * 1e-4
            return t + (1e-8 * (x[2] - .6 * x[1]) ** 2 if d > 1 else 0) + 2e-9 * sum((v - w) ** 2 for v, w in zip(x, depart[d]))
        angles = {}
        for d in DOIGTS:
            x, pas = list(depart[d]), 12.
            c = cout(d, x)
            while pas > .15:
                mieux = False
                for i in range(4):
                    for s in (-1, 1):
                        y = list(x); y[i] += s * pas; k = cout(d, y)
                        if k < c: x, c, mieux = y, k, True
                if not mieux: pas *= .6
            angles[d] = tuple(x)
        return angles

    def repousser(self, matrice, boite, doigts, avant=None):
        """Écarte au plus juste les doigts qui entrent dans la boîte, en partant de leur place à l'instant d'avant."""
        def cout(d, x):
            P, t = [matrice @ p for p in self.phalanges(d, x)], 0
            for i in range(3):
                for k in (0, .2, .4, .6, .8, 1):
                    p = P[i].lerp(P[i + 1], k); q = [abs(p[j]) - boite[j] for j in range(3)]
                    t += min(0, math.sqrt(sum(max(v, 0) ** 2 for v in q)) + min(max(q), 0) - RAYON[d][i] * .85) ** 2
                    if d > 1 and p.z > 0 and -.026 < p.x < boite[0] and abs(p.y) < boite[1]:   # jamais devant l'écran
                        t += min(p.z + boite[2] + RAYON[d][i], boite[0] + RAYON[d][i] - p.x) ** 2
            return 60 * t + 2e-8 * sum(c * (v - w) ** 2 for c, v, w in zip((1, 1, 1, 6), x, doigts[d]))
        sortie = {}
        for d in DOIGTS:
            x, pas = list((avant or doigts)[d]), 4.
            c = cout(d, x)
            while pas > .1 and c > 1e-10:
                mieux = False
                for i in range(4):
                    for s in (-1, 1):
                        y = list(x); y[i] += s * pas; k = cout(d, y)
                        if k < c: x, c, mieux = y, k, True
                if not mieux: pas *= .6
            sortie[d] = tuple(x)
        return sortie
