package depano.proche

import android.app.Application

class Depano : Application() {
    /** Vit aussi longtemps que l'application : une aide continue quand sa fenêtre n'est plus affichée. */
    val assistance by lazy { Assistance(this) }
}
