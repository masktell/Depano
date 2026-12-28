package depano.commun

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/** Champ de mot de passe, avec un œil pour voir ou cacher les caractères. */
@Composable
fun ChampSecret(saisie: TextFieldState, nom: String, modifier: Modifier, action: ImeAction = ImeAction.Default, valider: (() -> Unit)? = null) {
    var visible by remember { mutableStateOf(false) }
    OutlinedSecureTextField(
        saisie,
        modifier,
        label = { Text(nom) },
        trailingIcon = {
            IconButton({ visible = !visible }) {
                Icon(
                    painterResource(if (visible) R.drawable.oeil_ouvert else R.drawable.oeil_barre),
                    if (visible) "Cacher les caractères" else "Voir les caractères",
                )
            }
        },
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = action),
        onKeyboardAction = valider?.let { { _ -> it() } },
    )
}
