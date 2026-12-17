import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher

// Offscreen scenes render on the test thread. Run UI effects there too, so a
// Swing callback cannot force lazy-list layout in the middle of a frame.
internal class FrameDispatcher : CoroutineDispatcher() {
    private val events = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        events.add(block)
    }

    fun drain() {
        while (true) (events.poll() ?: break).run()
    }
}
