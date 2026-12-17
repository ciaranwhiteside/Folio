import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*

@Composable
internal fun ArticlePhoto(bitmap: ImageBitmap, alt: String) {
    var show by remember { mutableStateOf(false) }
    Image(
        bitmap,
        alt,
        Modifier.fillMaxWidth().heightIn(max = 440.dp).clickable(onClickLabel = "View full image") {
            show = true
        },
    )
    if (show)
        Dialog({ show = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            var scale by remember { mutableFloatStateOf(1f) }
            Surface(Modifier.fillMaxSize(), color = Color(0xff091b19), contentColor = Color.White) {
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    BoxWithConstraints(
                        Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        val w =
                            minOf(
                                maxWidth,
                                maxHeight * bitmap.width.toFloat() / bitmap.height.toFloat(),
                            ) * scale
                        Box(
                            Modifier.horizontalScroll(rememberScrollState())
                                .verticalScroll(rememberScrollState())
                        ) {
                            Image(
                                bitmap,
                                alt,
                                Modifier.width(w)
                                    .aspectRatio(bitmap.width.toFloat() / bitmap.height),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            alt,
                            Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton({ scale -= .5f }, enabled = scale > 1f) {
                            Text("−", color = Color.White)
                        }
                        TextButton({ scale = 1f }) {
                            Text("${(scale*100).toInt()}%", color = Color.White)
                        }
                        TextButton({ scale += .5f }, enabled = scale < 5f) {
                            Text("+", color = Color.White)
                        }
                        FilledTonalButton({ show = false }) { Text("Done") }
                    }
                }
            }
        }
}
