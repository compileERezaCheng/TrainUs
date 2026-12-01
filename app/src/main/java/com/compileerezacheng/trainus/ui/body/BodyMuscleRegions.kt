package com.compileerezacheng.trainus.ui.body

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathHitTester
import androidx.compose.ui.graphics.vector.PathParser
import com.compileerezacheng.trainus.domain.MuscleGroup

internal const val bodyArtWidth = 430f
internal const val bodyArtHeight = 780f

internal class BodyMuscleRegion(val group: MuscleGroup, val outline: Path) {
    private val hitTest = PathHitTester(outline)

    operator fun contains(point: Offset): Boolean = point in hitTest
}

internal fun bodyMuscleRegions(figure: BodyFigure, side: BodySide): List<BodyMuscleRegion> =
    when (figure) {
        BodyFigure.MALE -> if (side == BodySide.FRONT) maleFrontRegions() else maleBackRegions()
        BodyFigure.FEMALE -> if (side == BodySide.FRONT) femaleFrontRegions() else femaleBackRegions()
    }

// Contours use the original PNG viewport. Paired muscles mirror the left contour across x = 215.
private fun region(group: MuscleGroup, contour: String, paired: Boolean = true): BodyMuscleRegion {
    val outline = PathParser().parsePathString(contour).toPath()
    if (paired) {
        val mirror = Matrix().apply {
            this[0, 0] = -1f
            this[3, 0] = bodyArtWidth
        }
        val opposite = Path().apply {
            addPath(outline)
            transform(mirror)
        }
        outline.addPath(opposite)
    }
    return BodyMuscleRegion(group, outline)
}

private fun maleFrontRegions() = listOf(
    region(
        MuscleGroup.SHOULDERS,
        "M96 215 C88 199 95 172 110 160 C126 147 146 147 165 152 " +
            "C147 160 134 172 121 195 C110 201 104 207 96 215 Z",
    ),
    region(
        MuscleGroup.CHEST,
        "M165 156 C178 151 197 152 209 158 C212 171 211 192 208 210 " +
            "C202 223 181 229 166 225 C150 219 137 209 130 198 C138 179 151 165 165 156 Z",
    ),
    region(
        MuscleGroup.BICEPS,
        "M123 203 C134 209 137 226 132 243 C127 262 118 278 107 283 " +
            "C93 280 88 269 89 255 C91 234 104 210 123 203 Z",
    ),
    region(
        MuscleGroup.FOREARMS,
        "M84 272 C83 285 91 292 103 291 C100 309 88 327 78 347 " +
            "L65 373 Q59 383 52 379 C60 353 56 333 63 306 C68 291 76 279 84 272 Z",
    ),
    region(
        MuscleGroup.ABS,
        "M215 227 C229 226 240 227 247 239 C254 255 252 278 248 300 " +
            "C245 326 236 352 227 357 Q215 362 203 357 C194 352 185 326 182 300 " +
            "C178 278 176 255 183 239 C190 227 201 226 215 227 Z",
        paired = false,
    ),
    region(
        MuscleGroup.QUADRICEPS,
        "M154 382 C169 388 177 399 184 417 C190 439 197 460 197 480 " +
            "C195 503 186 527 174 535 C166 533 160 520 156 506 " +
            "C148 516 141 514 136 502 C122 468 127 413 144 389 Q150 383 154 382 Z",
    ),
    region(
        MuscleGroup.LEGS,
        "M183 398 Q198 407 207 415 C205 431 202 447 199 460 " +
            "C196 439 191 419 183 398 Z",
    ),
)

private fun femaleFrontRegions() = listOf(
    region(
        MuscleGroup.SHOULDERS,
        "M121 218 C116 198 122 174 137 164 C149 156 162 157 174 161 " +
            "C165 176 160 191 151 201 C141 202 130 210 121 218 Z",
    ),
    region(
        MuscleGroup.CHEST,
        "M178 173 C181 188 193 197 212 198 L212 237 C199 245 183 248 172 243 " +
            "C158 238 154 226 157 212 C159 197 169 183 178 173 Z",
    ),
    region(
        MuscleGroup.BICEPS,
        "M148 204 C156 212 158 225 153 240 C148 260 138 278 128 284 " +
            "C119 281 116 270 119 257 C122 235 135 214 148 204 Z",
    ),
    region(
        MuscleGroup.FOREARMS,
        "M115 276 Q117 289 128 294 C123 313 103 343 88 368 " +
            "L76 382 Q70 384 70 378 C81 353 82 330 90 310 C97 294 104 282 115 276 Z",
    ),
    region(
        MuscleGroup.ABS,
        "M215 247 C229 247 239 251 242 263 C247 284 240 321 232 340 " +
            "Q227 349 215 349 Q203 349 198 340 C190 321 183 284 188 263 C191 251 201 247 215 247 Z",
        paired = false,
    ),
    region(
        MuscleGroup.QUADRICEPS,
        "M154 359 C163 364 169 382 177 402 C188 426 197 457 198 481 " +
            "C196 505 186 529 178 531 C167 531 163 512 158 500 " +
            "C147 514 140 506 136 491 C125 444 127 389 145 367 Q150 362 154 359 Z",
    ),
    region(
        MuscleGroup.LEGS,
        "M175 382 Q189 393 208 401 C207 418 203 441 199 458 " +
            "C195 434 184 405 175 382 Z",
    ),
)

private fun maleBackRegions() = listOf(
    region(
        MuscleGroup.TRAPS,
        "M205 102 C195 116 172 133 146 147 C164 154 178 164 184 183 " +
            "C190 202 194 228 209 252 C212 231 211 208 211 184 C211 157 207 125 205 102 Z",
    ),
    region(
        MuscleGroup.SHOULDERS,
        "M96 211 C91 194 96 172 111 161 C125 150 142 149 159 158 " +
            "Q169 163 175 171 C159 170 147 184 133 195 Q113 203 96 211 Z",
    ),
    region(
        MuscleGroup.UPPER_BACK,
        "M134 198 C147 190 162 178 176 176 C183 186 188 202 190 217 " +
            "C174 223 148 219 134 207 Q132 202 134 198 Z",
    ),
    region(
        MuscleGroup.LATS,
        "M137 212 C152 221 170 226 189 222 C194 231 200 245 207 256 " +
            "C207 274 202 293 200 311 C181 299 166 280 150 258 C144 248 134 226 137 212 Z",
    ),
    region(
        MuscleGroup.LOWER_BACK,
        "M215 269 C219 288 228 302 244 313 L266 320 C244 324 225 334 215 344 " +
            "C205 334 186 324 164 320 L186 313 C202 302 211 288 215 269 Z",
        paired = false,
    ),
    region(
        MuscleGroup.TRICEPS,
        "M123 203 C135 208 137 223 132 238 C126 252 115 267 110 279 " +
            "Q102 285 96 282 C87 274 85 260 88 246 C92 227 105 209 123 203 Z",
    ),
    region(
        MuscleGroup.FOREARMS,
        "M84 275 Q88 287 98 291 C94 316 78 346 65 372 " +
            "Q59 383 56 376 C62 349 60 330 66 308 C70 293 77 281 84 275 Z",
    ),
    region(
        MuscleGroup.GLUTES,
        "M178 329 C193 328 211 339 214 358 C215 376 211 397 200 410 " +
            "C189 422 165 422 155 410 C143 394 147 376 151 355 C155 340 164 331 178 329 Z",
    ),
    region(
        MuscleGroup.HAMSTRINGS,
        "M157 416 C171 425 188 420 203 407 C208 424 202 449 194 474 " +
            "C188 495 181 526 177 548 C169 535 169 514 164 495 C158 517 151 530 143 548 " +
            "C138 529 137 499 131 471 C132 446 141 426 157 416 Z",
    ),
    region(
        MuscleGroup.CALVES,
        "M145 546 C153 549 158 564 163 570 C174 573 180 592 179 613 " +
            "C178 637 167 655 157 677 L149 704 C143 695 144 672 140 660 " +
            "C126 649 117 631 117 610 C116 585 131 558 145 546 Z",
    ),
    region(
        MuscleGroup.BACK,
        "M214 177 Q215 175 216 177 C220 202 218 237 218 261 " +
            "L215 269 L212 261 C212 237 210 202 214 177 Z",
        paired = false,
    ),
)

private fun femaleBackRegions() = listOf(
    region(
        MuscleGroup.TRAPS,
        "M207 114 C204 133 186 148 169 153 C184 156 195 165 211 177 " +
            "C213 159 211 132 207 113 Z",
    ),
    region(
        MuscleGroup.SHOULDERS,
        "M121 215 C117 203 119 180 132 168 C144 157 158 157 174 165 " +
            "C171 172 160 181 149 195 Q131 202 121 215 Z",
    ),
    region(
        MuscleGroup.UPPER_BACK,
        "M153 194 Q164 181 179 174 C188 186 194 201 194 212 " +
            "Q190 224 181 225 C169 223 155 216 150 208 Q149 203 153 194 Z",
    ),
    region(
        MuscleGroup.LATS,
        "M157 239 C173 245 191 243 209 240 C207 261 203 280 194 297 " +
            "C181 286 166 261 157 239 Z",
    ),
    region(
        MuscleGroup.LOWER_BACK,
        "M215 251 C218 271 226 292 237 302 L260 318 Q238 329 215 326 " +
            "Q192 329 170 318 L193 302 C204 292 212 271 215 251 Z",
        paired = false,
    ),
    region(
        MuscleGroup.TRICEPS,
        "M145 204 C154 210 157 223 153 237 C148 254 137 272 130 282 " +
            "C120 282 117 272 118 260 C121 238 133 211 145 204 Z",
    ),
    region(
        MuscleGroup.FOREARMS,
        "M115 276 Q118 287 128 291 C122 312 103 343 88 367 " +
            "L76 382 Q71 384 71 377 C81 352 83 331 90 310 C97 294 104 283 115 276 Z",
    ),
    region(
        MuscleGroup.GLUTES,
        "M180 338 C196 337 212 347 214 365 C215 388 205 407 192 413 " +
            "C178 421 158 417 150 405 C140 389 148 360 159 348 Q168 340 180 338 Z",
    ),
    region(
        MuscleGroup.HAMSTRINGS,
        "M155 416 C173 425 192 419 209 405 C210 425 202 449 196 470 " +
            "C191 494 184 526 180 546 C171 532 170 511 165 493 C161 514 152 537 147 548 " +
            "C143 530 144 504 139 483 C134 457 140 432 155 416 Z",
    ),
    region(
        MuscleGroup.CALVES,
        "M150 550 Q157 554 163 572 C172 575 177 595 178 616 " +
            "C176 637 164 659 157 679 L151 705 C145 693 145 672 141 661 " +
            "C131 647 128 631 128 613 C128 587 140 565 150 550 Z",
    ),
    region(
        MuscleGroup.BACK,
        "M211 239 Q215 238 219 239 L220 263 Q215 270 210 263 Z",
        paired = false,
    ),
)
