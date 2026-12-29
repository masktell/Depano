package depano.proche

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceTest {
    private fun Place.surTelephone() = dans(1080, 2200, 600, 120)

    @Test fun `reste où le doigt le pose`() = assertEquals(Place(-100, 900), Place(-100, 900).surTelephone())

    @Test fun `ne sort pas de l'écran`() {
        assertEquals(Place(240, 2080), Place(5000, 5000).surTelephone())
        assertEquals(Place(-240, 0), Place(-5000, -5000).surTelephone())
    }

    @Test fun `un bandeau plus grand que l'écran reste au milieu`() = assertEquals(Place(), Place(50, 50).dans(400, 100, 600, 120))
}
