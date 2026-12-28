package depano.application

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.TextureView
import android.graphics.SurfaceTexture.OnFrameAvailableListener
import android.opengl.GLES11Ext
import android.view.Surface
import depano.gestes.Cadre
import depano.gestes.Presentation
import depano.gestes.Salle
import depano.gestes.Vue
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.webrtc.EglBase

private const val PERIODE_VOYANTS_MS = 60L
private const val NET = 1e-4f

/**
 * Salle de supervision : une image à 360° déjà éclairée (salle/salle.py), à laquelle s'ajoutent les voyants,
 * les impulsions dans les câbles et la bordure de l'écran du PC. Dessinée sur son propre fil.
 * La main qui prend le smartphone vient de deux films calculés dans la même salle (salle/animation.py).
 */
class VueSalle(contexte: Context, private val prete: () -> Unit = {}) : TextureView(contexte), TextureView.SurfaceTextureListener {
    private class Etat(val projection: FloatArray, val coins: FloatArray, val echelle: Float, val marge: Float, val visible: Boolean, val main: Cadre)

    private val fil = HandlerThread("Salle").apply { start() }
    private val taches = Handler(fil.looper)
    private val dessin = Runnable { dessiner() }

    @Volatile
    private var etat: Etat? = null

    @Volatile
    private var montree = true

    /** Image à afficher sur l'écran du PC, pas encore donnée à la carte graphique. */
    @Volatile
    private var aAfficher: Bitmap? = null

    /** Dernière image de l'écran, gardée si la surface est recréée. */
    private var affichee: Bitmap? = null

    /** Instant du mouvement de la main, voir [Presentation] : 0 quand le smartphone est sur le bureau. */
    @Volatile
    private var instant = 0f

    // Seulement sur le fil de la salle.
    private var film: Film? = null
    private var egl: EglBase? = null
    private var rendu: RenduSalle? = null
    private var annoncee = false

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun placer(salle: Salle, vue: Vue) {
        etat = Etat(salle.projection(), salle.coinsDansLaSalle(), salle.echelle, vue.marge, salle.visible, Presentation(salle, Presentation.partDuTrajet(instant)).image)
        demander()
    }

    /** Dessine [image] sur l'écran du PC, avec la salle. */
    fun afficher(image: Bitmap) {
        affichee = image
        aAfficher = image
        demander()
    }

    /**
     * Joue le film où la main prend le smartphone, ou le repose. [avance] reçoit chaque instant sur le fil principal,
     * jusqu'à [Presentation.FIN] ou 0. Sans surface prête, le mouvement est immédiat.
     */
    fun jouer(prendre: Boolean, avance: (Float) -> Unit) {
        val fin = if (prendre) Presentation.FIN else 0f
        fun arrivee() {
            instant = fin
            demander()
            post { avance(fin) }
        }
        taches.post {
            arreterFilm()
            val rendu = rendu ?: return@post arrivee()
            rendu.finFilm = ::arrivee
            rendu.imageFilm = { us ->
                val t = us / 1e6f
                instant = if (prendre) Presentation.DEBUT + t else (Presentation.FIN - t).coerceAtLeast(Presentation.DEBUT)
                val i = instant
                post { avance(i) }
                dessiner()
            }
            film = Film(context, if (prendre) "salle/prendre.mp4" else "salle/reposer.mp4", rendu.surfaceFilm(taches)) {
                taches.post {
                    if (film != null) {
                        film = null
                        arrivee()
                    }
                }
            }
        }
    }

    /** Met directement le smartphone en main ou sur le bureau. */
    fun montrerSmartphone(enMain: Boolean) {
        instant = if (enMain) Presentation.FIN else 0f
        demander()
    }

    private fun arreterFilm() {
        film?.arreter()
        film = null
    }

    fun liberer() {
        taches.removeCallbacks(dessin)
        taches.post {
            fermer()
            fil.quitSafely()
        }
    }

    override fun onWindowVisibilityChanged(visibilite: Int) {
        super.onWindowVisibilityChanged(visibilite)
        montree = visibilite == VISIBLE
        demander()
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, largeur: Int, hauteur: Int) {
        taches.post {
            egl = EglBase.create(null, EglBase.CONFIG_PLAIN).apply {
                createSurface(surface)
                makeCurrent()
            }
            rendu = RenduSalle(context)
        }
        aAfficher = affichee
        demander()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, largeur: Int, hauteur: Int) = demander()

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        taches.post {
            fermer()
            surface.release()
        }
        return false
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun demander() {
        taches.removeCallbacks(dessin)
        taches.post(dessin)
    }

    private fun dessiner() {
        val (egl, rendu, etat) = Triple(egl ?: return, rendu ?: return, etat ?: return)
        if (!montree || !etat.visible) return
        aAfficher?.let {
            aAfficher = null
            rendu.changerEcran(it)
        }
        rendu.dessiner(egl.surfaceWidth(), egl.surfaceHeight(), etat.projection, etat.coins, etat.echelle, etat.marge, etat.main, instant)
        egl.swapBuffers()
        // Les faces encore absentes d'abord, puis seulement le clignotement.
        val reste = rendu.chargerSuivante()
        if (!reste && !annoncee) {
            annoncee = true
            post(prete)
        }
        taches.removeCallbacks(dessin)
        taches.postDelayed(dessin, if (reste) 0 else PERIODE_VOYANTS_MS)
    }

    private fun fermer() {
        // Le mouvement interrompu se termine sans film.
        if (film != null) {
            arreterFilm()
            rendu?.finFilm?.invoke()
        }
        rendu?.fermer()
        rendu = null
        egl?.release()
        egl = null
    }
}

private class RenduSalle(private val contexte: Context) {
    private class Programme(sommets: String, couleurs: String) {
        val id = GLES20.glCreateProgram()

        init {
            for ((type, source) in listOf(GLES20.GL_VERTEX_SHADER to sommets, GLES20.GL_FRAGMENT_SHADER to couleurs)) {
                val s = GLES20.glCreateShader(type)
                GLES20.glShaderSource(s, source)
                GLES20.glCompileShader(s)
                val ok = IntArray(1)
                GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
                check(ok[0] != 0) { GLES20.glGetShaderInfoLog(s) }
                GLES20.glAttachShader(id, s)
            }
            GLES20.glLinkProgram(id)
        }

        fun utiliser() = GLES20.glUseProgram(id)
        fun u(nom: String) = GLES20.glGetUniformLocation(id, nom)
        fun a(nom: String) = GLES20.glGetAttribLocation(id, nom)
    }

    private val face = Programme(
        "attribute vec3 p;attribute vec2 t;uniform mat4 m;varying vec2 v;void main(){v=t;gl_Position=m*vec4(p,1.);}",
        "precision mediump float;varying vec2 v;uniform sampler2D i;void main(){gl_FragColor=vec4(texture2D(i,v).rgb,1.);}",
    )
    private val voyants = Programme(
        """attribute vec3 p;attribute vec2 g;attribute vec2 k;uniform mat4 m;uniform highp float t,e;varying vec3 c;
        highp float h(highp float a){return fract(sin(a*12.9898)*43758.5453);}
        void main(){highp float s=dot(p,vec3(97.3,41.7,13.1)),b;
          if(g.y<.5)b=.10+.90*step(.45,h(floor(t*(5.+6.*h(s)))+s));
          else if(g.y<1.5)b=.06+.94*step(.55,h(floor(t*(7.+7.*h(s)))+s))*step(.35,h(floor(t*.5+h(s)*9.)+s));
          else if(g.y<2.5)b=.15+.85*step(.5,fract(t*.5+k.x*.001));
          else b=exp(-9.*fract(t*.42-k.x*.001/1.7));
          vec3 l=g.x<.5?vec3(.26,.85,.95):g.x<1.5?vec3(.25,1.,.50):g.x<2.5?vec3(1.,.50,.12):vec3(.25,.50,1.);
          gl_Position=m*vec4(p,1.);highp float d=k.y*.000001*e*5.;gl_PointSize=clamp(d,5.,90.);c=l*b*min(1.,.35+d*d*.012);}""",
        """precision mediump float;varying vec3 c;void main(){float r=length(gl_PointCoord-.5)*2.;
          float n=1.-smoothstep(.16,.36,r),a=pow(max(1.-r,0.),2.4);gl_FragColor=vec4(c*(n*1.1+a*.6)+vec3(.45)*n*c.g,1.);}""",
    )
    private val bordure = Programme(
        "attribute vec3 p;attribute vec2 t;uniform mat4 m;varying highp vec2 v;void main(){v=t;gl_Position=m*vec4(p,1.);}",
        // v : distance au centre, en pixels. d : distance au bord extérieur de l'écran.
        """precision highp float;varying highp vec2 v;uniform vec2 l;uniform float b;void main(){
          vec2 q=abs(v)-l-b+b*1.4;float d=length(max(q,0.))+min(max(q.x,q.y),0.)-b*1.4;
          vec2 i=abs(v)-l;float n=max(i.x,i.y);
          vec3 c=mix(vec3(.030,.042,.062),vec3(.10,.14,.19),smoothstep(-b*.55,-b*.15,d)*(1.-smoothstep(-b*.15,0.,d)));
          c=mix(c,vec3(.10,.50,.58),smoothstep(-1.5,0.,n)*(1.-smoothstep(0.,2.,n))*.55);
          if(n<0.)c=vec3(0.);
          float f=1.-smoothstep(-.7,.7,d);gl_FragColor=vec4(mix(vec3(.10,.55,.66),c,f),max(f,.38*exp(-max(d,0.)/(b*1.1))));}""",
    )

    // Image de la main à gauche du film, transparence à droite. Couleurs déjà multipliées par la transparence.
    private val mainFilm = Programme(
        "attribute vec3 p;attribute vec2 t;uniform mat4 m,x;varying vec2 v,w;varying float c;void main(){c=t.x;v=(x*vec4(t.x*.5,1.-t.y,0.,1.)).xy;w=(x*vec4(t.x*.5+.5,1.-t.y,0.,1.)).xy;gl_Position=m*vec4(p,1.);}",
        """#extension GL_OES_EGL_image_external : require
        precision mediump float;varying vec2 v,w;varying float c;uniform samplerExternalOES i;uniform float o,f;
        void main(){float a=clamp((texture2D(i,w).g-.012)*1.025,0.,1.);gl_FragColor=vec4(min(texture2D(i,v).rgb,vec3(a)),a)*o*smoothstep(0.,f,c)*smoothstep(0.,f,1.-c);}""",
    )
    private val calque = Programme(
        "attribute vec3 p;attribute vec2 t;uniform mat4 m;varying vec2 v;void main(){v=t;gl_Position=m*vec4(p,1.);}",
        "precision mediump float;varying vec2 v;uniform sampler2D i;uniform float o,f;void main(){gl_FragColor=texture2D(i,v)*o*smoothstep(0.,f,v.x)*smoothstep(0.,f,1.-v.x);}",
    )

    // Écran de veille de l'ordinateur : ondes et logo, les mêmes que sur le smartphone (salle/ecrans.html).
    private val veille = Programme(
        "attribute vec3 p;attribute vec2 t;uniform mat4 m;varying highp vec2 v;void main(){v=t;gl_Position=m*vec4(p,1.);}",
        """precision highp float;varying highp vec2 v;uniform sampler2D i;uniform float o,t;void main(){
          vec2 p=(v-.5)*vec2(1.7778,1.);vec3 c=mix(vec3(.02,.33,.47),vec3(.03,.49,.65),exp(-3.*dot(p,p)));
          for(int k=0;k<4;k++){float f=float(k),y=p.y-.22-.16*sin(p.x*(2.4+f*.7)+f*1.9+t*(.22+f*.06))*cos(p.x*1.1+f-t*.10);
            vec3 l=k==0?vec3(.26,.85,.91):k==1?vec3(.17,.68,.75):k==2?vec3(.44,.89,.65):vec3(.11,.50,.58);
            c+=l*(.75*(1.-smoothstep(.0015,.0055,abs(y)))+.10*exp(-abs(y)*45.));}
          vec2 q=(p-vec2(0.,-.10+.010*sin(t*.7)))/.40+.5;
          if(q.x>0.&&q.x<1.&&q.y>0.&&q.y<1.){vec4 g=texture2D(i,q);c=c*(1.-g.a)+g.rgb;}
          gl_FragColor=vec4(c,1.)*o;}""",
    )

    private class Face(val nom: String, val coin: (Float, Float) -> FloatArray) { var texture = 0 }

    // Même orientation que les vues calculées par salle.py.
    private val faces = listOf(
        Face("avant") { x, y -> floatArrayOf(x, y, -1f) },
        Face("bas") { x, y -> floatArrayOf(x, -1f, -y) },
        Face("haut") { x, y -> floatArrayOf(x, 1f, y) },
        Face("gauche") { x, y -> floatArrayOf(-1f, y, -x) },
        Face("droite") { x, y -> floatArrayOf(1f, y, x) },
        Face("arriere") { x, y -> floatArrayOf(-x, y, 1f) },
    )
    private val points: ByteBuffer = contexte.assets.open("salle/points.bin").use { it.readBytes() }
        .let { ByteBuffer.allocateDirect(it.size).order(ByteOrder.LITTLE_ENDIAN).put(it).apply { flip() } }
    private val depart = SystemClock.uptimeMillis()

    /** Renvoie vrai s'il reste des faces à charger. */
    fun chargerSuivante(): Boolean {
        val f = (faces + calques).firstOrNull { it.texture == 0 } ?: return false
        val image = contexte.assets.open("salle/${f.nom}.webp").use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false })
        } ?: error("Image illisible : ${f.nom}")
        val id = nouvelleTexture()
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0)
        image.recycle()
        f.texture = id
        return (faces + calques).any { it.texture == 0 }
    }

    /** Bureau sans le smartphone, à sa place dans la face avant, et main immobile à la fin du mouvement. */
    private val bureau = Face("bureau") { x, y -> floatArrayOf(BUREAU_X + x * BUREAU_L, BUREAU_Y + y * BUREAU_H, -1f) }
    private val mainFin = Face("main") { x, y -> floatArrayOf(x, y, 0f) }
    private val logo = Face("logo") { x, y -> floatArrayOf(x, y, 0f) }
    private val calques = listOf(bureau, mainFin, logo)

    private var textureFilm = 0
    private var filmPret = false
    private var recepteur: SurfaceTexture? = null
    private var surface: Surface? = null
    private val transformation = FloatArray(16)
    var imageFilm: (Long) -> Unit = {}
    var finFilm: (() -> Unit)? = null

    fun surfaceFilm(taches: Handler): Surface {
        filmPret = false
        surface?.let { return it }
        textureFilm = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        val r = SurfaceTexture(textureFilm)
        r.setOnFrameAvailableListener(OnFrameAvailableListener {
            if (recepteur !== it) return@OnFrameAvailableListener
            it.updateTexImage()
            it.getTransformMatrix(transformation)
            filmPret = true
            imageFilm(it.timestamp / 1000)
        }, taches)
        recepteur = r
        return Surface(r).also { surface = it }
    }

    fun fermer() {
        surface?.release()
        recepteur?.release()
        recepteur = null
    }

    private fun dessinerMain(largeur: Int, hauteur: Int, cadre: Cadre, instant: Float) {
        // Au début, la main n'est pas encore là : le smartphone du film remplace peu à peu celui de la salle.
        val debut = ((instant - Presentation.DEBUT) / .1f).coerceIn(0f, 1f)
        val fin = if (mainFin.texture == 0) 0f else ((instant - Presentation.FIN + .12f) / .12f).coerceIn(0f, 1f)
        val (g, d) = cadre.gauche / largeur * 2 - 1 to cadre.droite / largeur * 2 - 1
        val (h, b) = 1 - cadre.haut / hauteur * 2 to 1 - cadre.bas / hauteur * 2
        val coins = listOf(floatArrayOf(g, h, 0f), floatArrayOf(d, h, 0f), floatArrayOf(g, b, 0f), floatArrayOf(d, b, 0f))
        val textures = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        // Sur un écran large, les côtés de l'image se voient : ils sont fondus dans la salle.
        val fondu = if (cadre.gauche > largeur * .01f) .08f else NET
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        if (filmPret && fin < 1f) {
            mainFilm.utiliser()
            GLES20.glUniform1f(mainFilm.u("o"), debut)
            GLES20.glUniform1f(mainFilm.u("f"), fondu)
            GLES20.glUniformMatrix4fv(mainFilm.u("x"), 1, false, transformation, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureFilm)
            rectangle(mainFilm, IDENTITE, coins, textures)
        }
        if (fin > 0f) poserCalque(mainFin, IDENTITE, coins, fin, fondu)
    }

    private fun poserCalque(f: Face, projection: FloatArray, coins: List<FloatArray>, opacite: Float, fondu: Float = NET) {
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        calque.utiliser()
        GLES20.glUniform1f(calque.u("o"), opacite)
        GLES20.glUniform1f(calque.u("f"), fondu)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, f.texture)
        rectangle(calque, projection, coins, floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
    }

    private var ecran = 0

    fun changerEcran(image: Bitmap) {
        if (ecran == 0) ecran = nouvelleTexture()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ecran)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0)
    }

    private fun nouvelleTexture(): Int {
        val id = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        for ((reglage, valeur) in listOf(
            GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE,
        )) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, reglage, valeur)
        return id
    }

    fun dessiner(largeur: Int, hauteur: Int, projection: FloatArray, coins: FloatArray, echelle: Float, marge: Float, main: Cadre, instant: Float) {
        GLES20.glViewport(0, 0, largeur, hauteur)
        GLES20.glClearColor(0.004f, 0.008f, 0.014f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glDisable(GLES20.GL_BLEND)
        for (f in faces) {
            if (f.texture == 0) continue
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, f.texture)
            rectangle(face, projection, listOf(f.coin(-1f, 1f), f.coin(1f, 1f), f.coin(-1f, -1f), f.coin(1f, -1f)), floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        }
        GLES20.glEnable(GLES20.GL_BLEND)
        if (instant >= Presentation.CONTACT && bureau.texture != 0) {
            poserCalque(bureau, projection, listOf(bureau.coin(-1f, 1f), bureau.coin(1f, 1f), bureau.coin(-1f, -1f), bureau.coin(1f, -1f)), 1f)
        }
        // Pas de voyants avant l'image qui les porte.
        if (faces[0].texture != 0) clignoter(projection, echelle)
        border(projection, coins, echelle, marge)
        if (ecran != 0) {
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ecran)
            val c = List(4) { coins.copyOfRange(3 * it, 3 * it + 3) }
            rectangle(face, projection, listOf(c[0], c[1], c[3], c[2]), floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            GLES20.glEnable(GLES20.GL_BLEND)
        }
        val part = Presentation.veille(instant)
        if (part > 0f && logo.texture != 0) {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            veille.utiliser()
            GLES20.glUniform1f(veille.u("o"), part)
            GLES20.glUniform1f(veille.u("t"), (SystemClock.uptimeMillis() - depart) / 1000f)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, logo.texture)
            val c = List(4) { coins.copyOfRange(3 * it, 3 * it + 3) }
            rectangle(veille, projection, listOf(c[0], c[1], c[3], c[2]), floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        }
        if (instant >= Presentation.DEBUT) dessinerMain(largeur, hauteur, main, instant)
    }

    private fun clignoter(projection: FloatArray, echelle: Float) {
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        voyants.utiliser()
        GLES20.glUniformMatrix4fv(voyants.u("m"), 1, false, projection, 0)
        GLES20.glUniform1f(voyants.u("t"), (SystemClock.uptimeMillis() - depart) / 1000f)
        GLES20.glUniform1f(voyants.u("e"), echelle)
        val pas = 12
        val attributs = listOf(voyants.a("p"), voyants.a("g"), voyants.a("k"))
        points.position(0)
        GLES20.glVertexAttribPointer(attributs[0], 3, GLES20.GL_SHORT, true, pas, points)
        points.position(6)
        GLES20.glVertexAttribPointer(attributs[1], 2, GLES20.GL_UNSIGNED_BYTE, false, pas, points)
        points.position(8)
        GLES20.glVertexAttribPointer(attributs[2], 2, GLES20.GL_UNSIGNED_SHORT, false, pas, points)
        attributs.forEach(GLES20::glEnableVertexAttribArray)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, points.capacity() / pas)
        attributs.forEach(GLES20::glDisableVertexAttribArray)
    }

    private fun border(projection: FloatArray, coins: FloatArray, echelle: Float, marge: Float) {
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val (x, y) = coins[3] to coins[4]
        val (l, h) = x * echelle to y * echelle
        // Au-delà de la bordure, la lueur de l'écran.
        val plus = marge * 6
        val (dx, dy) = x + plus / echelle to y + plus / echelle
        bordure.utiliser()
        GLES20.glUniform2f(bordure.u("l"), l, h)
        GLES20.glUniform1f(bordure.u("b"), marge)
        rectangle(
            bordure, projection,
            listOf(floatArrayOf(-dx, dy, -1f), floatArrayOf(dx, dy, -1f), floatArrayOf(-dx, -dy, -1f), floatArrayOf(dx, -dy, -1f)),
            floatArrayOf(-l - plus, h + plus, l + plus, h + plus, -l - plus, -h - plus, l + plus, -h - plus),
        )
    }

    private fun rectangle(programme: Programme, projection: FloatArray, sommets: List<FloatArray>, textures: FloatArray) {
        programme.utiliser()
        GLES20.glUniformMatrix4fv(programme.u("m"), 1, false, projection, 0)
        val (p, t) = programme.a("p") to programme.a("t")
        GLES20.glVertexAttribPointer(p, 3, GLES20.GL_FLOAT, false, 0, tampon(sommets.flatMap { it.asList() }.toFloatArray()))
        GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 0, tampon(textures))
        GLES20.glEnableVertexAttribArray(p)
        GLES20.glEnableVertexAttribArray(t)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(p)
        GLES20.glDisableVertexAttribArray(t)
    }

    private fun tampon(valeurs: FloatArray) =
        ByteBuffer.allocateDirect(valeurs.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(valeurs).apply { flip() }

    private companion object {
        val IDENTITE = FloatArray(16) { if (it % 5 == 0) 1f else 0f }

        // Zone « sans_telephone » de salle/salle.py : milieu et demi-dimensions.
        const val BUREAU_X = 2 * 1830 / 2880f - 1
        const val BUREAU_Y = 1 - 2 * 2151 / 2880f
        const val BUREAU_L = 540 / 2880f
        const val BUREAU_H = 600 / 2880f
    }
}
