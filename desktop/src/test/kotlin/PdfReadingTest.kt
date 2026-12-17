@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import java.io.File
import kotlin.test.*

class PdfReadingTest {
    @Test fun narrowAndWideTextView() {
        for (w in listOf(350, 800)) {
            val scene = ImageComposeScene(width = w, height = 300, density = Density(1f)) {
                MaterialTheme(colorScheme = if (w == 350) darkColorScheme() else lightColorScheme()) {
                    Surface {
                        PdfTextPanel(
                            "The aurora on the coast was visible for several hours after sunset.",
                            1, if (w == 350) 150 else 100, "aurora",
                        ) {}
                    }
                }
            }
            try {
                scene.render().use {
                    File("build/pdf-text-$w.png").writeBytes(it.encodeToData()!!.bytes)
                }
            } finally {
                scene.close()
            }
        }
    }
}
