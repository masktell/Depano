package depano.application

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private class Ligne(val geste: String, val effet: String, val dessin: DrawScope.(Color) -> Unit)

private val LIGNES = listOf(
    Ligne("Toucher", "Clic") { doigt(it, .5f, .5f); onde(it, .3f) },
    Ligne("Toucher deux fois", "Double-clic") { doigt(it, .5f, .5f); onde(it, .3f); onde(it, .44f) },
    Ligne("Appui long", "Clic droit") { doigt(it, .5f, .5f); duree(it, .5f) },
    Ligne("Appui long, puis glisser", "Déplacer un élément") { doigt(it, .26f, .5f); duree(it, .26f); fleche(it, .56f, .5f, .96f, .5f) },
    Ligne("Glisser deux doigts", "Faire défiler") {
        doigt(it, .28f, .5f); doigt(it, .56f, .5f)
        fleche(it, .86f, .5f, .86f, .1f); fleche(it, .86f, .5f, .86f, .9f)
    },
    Ligne("Écarter deux doigts", "Zoomer") {
        doigt(it, .38f, .62f); doigt(it, .62f, .38f)
        fleche(it, .26f, .74f, .06f, .94f); fleche(it, .74f, .26f, .94f, .06f)
    },
    Ligne("Rapprocher deux doigts", "Prendre du recul dans la salle") {
        doigt(it, .1f, .9f); doigt(it, .9f, .1f)
        fleche(it, .2f, .8f, .42f, .58f); fleche(it, .8f, .2f, .58f, .42f)
    },
    Ligne("Glisser un doigt", "Se déplacer dans l'image zoomée") { doigt(it, .2f, .5f); fleche(it, .42f, .5f, .94f, .5f) },
    Ligne("Glisser un doigt autour de l'écran", "Regarder la salle") {
        doigt(it, .5f, .62f); fleche(it, .3f, .3f, .04f, .3f); fleche(it, .7f, .3f, .96f, .3f)
    },
)

/** Couvre tout l'écran, dans sa propre fenêtre : un toucher n'atteint pas le PC. */
@Composable
fun LegendeGestes(fermer: () -> Unit) = Dialog(fermer, DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(16.dp)) {
            Text("Les gestes", style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(20.dp)) {
                for (ligne in LIGNES) {
                    Row(
                        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        Arrangement.spacedBy(20.dp),
                        Alignment.CenterVertically,
                    ) {
                        val couleur = MaterialTheme.colorScheme.primary
                        Canvas(Modifier.size(56.dp)) { ligne.dessin(this, couleur) }
                        Column {
                            Text(ligne.geste, style = MaterialTheme.typography.titleMedium)
                            Text(ligne.effet, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            Button(fermer, Modifier.fillMaxWidth()) { Text("Fermer") }
        }
    }
}

private fun DrawScope.point(x: Float, y: Float) = Offset(size.width * x, size.height * y)
private val DrawScope.trait get() = Stroke(size.width * .05f, cap = StrokeCap.Round)

private fun DrawScope.doigt(couleur: Color, x: Float, y: Float) = drawCircle(couleur, size.width * .12f, point(x, y))

private fun DrawScope.onde(couleur: Color, rayon: Float) = drawCircle(couleur, size.width * rayon, style = trait)

/** Trois quarts de cadran autour du doigt. */
private fun DrawScope.duree(couleur: Color, x: Float) {
    val rayon = size.width * .23f
    drawArc(couleur, -90f, 270f, false, point(x, .5f) - Offset(rayon, rayon), Size(rayon * 2, rayon * 2), style = trait)
}

private fun DrawScope.fleche(couleur: Color, x1: Float, y1: Float, x2: Float, y2: Float) {
    val bout = point(x2, y2)
    val retour = (point(x1, y1) - bout).let { it / it.getDistance() } * (size.width * .14f)
    val cote = Offset(-retour.y, retour.x)
    for (depart in listOf(point(x1, y1), bout + retour + cote, bout + retour - cote))
        drawLine(couleur, depart, bout, trait.width, StrokeCap.Round)
}
