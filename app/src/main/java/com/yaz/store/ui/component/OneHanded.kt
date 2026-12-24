package com.yaz.store.ui.component

import androidx.compose.runtime.staticCompositionLocalOf

/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * The side the thumb's main actions sit on: END for a right hand (the default), START for a left hand.
 * FlorisBoard's one-handed side, as it is.
 * https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/ime/onehanded/OneHandedMode.kt#OneHandedMode
 */
enum class OneHandedMode {
    START,
    END;
}

/**
 * The app's Left-handed setting, read by the screens and the shared components that put an action on the thumb's
 * side, as FlorisBoard's ImeUi reads its one-handed side (prefs.keyboard.oneHandedMode) where its row is laid out:
 * an element laid before or after the others of its row. The layout direction is never touched. False (right hand)
 * unless the app provides it, so an app that never sets it draws as before.
 * https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/FlorisImeService.kt#ImeUi
 * not ported: ImeUi's keyboard, IME window, OneHandedPanel and its scale factor (only the side read where a row is
 * laid out); OneHandedMode.OFF (two sides only)
 */
val LocalLeftHanded = staticCompositionLocalOf { false }
