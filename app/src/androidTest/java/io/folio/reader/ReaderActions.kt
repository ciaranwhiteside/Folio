package io.folio.reader

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

/** Follow the same compact toolbar path as a reader, including with enlarged system text. */
internal fun UiDevice.readerAction(label: String) {
    val menu = By.desc("More reading options")
    check(wait(Until.hasObject(By.desc("Reading preferences")), 10000))
    if (hasObject(menu)) {
        findObject(menu).click()
        checkNotNull(wait(Until.findObject(By.text(label)), 5000)) { "Missing menu item $label" }.click()
    } else {
        checkNotNull(wait(Until.findObject(By.desc(label)), 5000)) { "Missing action $label" }.click()
    }
}
