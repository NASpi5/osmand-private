package net.osmand.plus.mine.map

import androidx.compose.material3.Typography
import androidx.compose.ui.unit.sp

/**
 * The sizes of all words on our pages: a name 16 over 20, what is said of it 14 over 20, small print 12 over 16, a heading 22 over 28, a time that
 * counts 28 over 36. Letters stand as far apart as the font itself puts them; Material spreads those of 16 and less.
 */
internal val LETTERS = Typography().run {
	copy(
		titleMedium = titleMedium.copy(lineHeight = 20.sp, letterSpacing = 0.sp),
		titleSmall = titleSmall.copy(letterSpacing = 0.sp),
		bodyLarge = bodyLarge.copy(lineHeight = 20.sp, letterSpacing = 0.sp),
		bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
		bodySmall = bodySmall.copy(letterSpacing = 0.sp),
		labelLarge = labelLarge.copy(letterSpacing = 0.sp),
		labelMedium = labelMedium.copy(letterSpacing = 0.sp),
		labelSmall = labelSmall.copy(letterSpacing = 0.sp)
	)
}
