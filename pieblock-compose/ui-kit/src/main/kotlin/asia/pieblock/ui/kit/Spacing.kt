package asia.pieblock.ui.kit

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/** 竖向间距。 */
@Composable
fun VGap(size: Dp) {
    Spacer(Modifier.height(size))
}

/** 横向间距。 */
@Composable
fun HGap(size: Dp) {
    Spacer(Modifier.width(size))
}
