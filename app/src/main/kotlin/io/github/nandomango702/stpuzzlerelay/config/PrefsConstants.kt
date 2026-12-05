package io.github.nandomango702.stpuzzlerelay.config

/** Constants used for preference names/prefixes/values.  */
object PrefsConstants {
    const val CATEGORY_CHOOSER = "gameChooser"
    const val CHOOSER_STYLE_KEY = "chooserStyle"
    const val CATEGORY_THIS_GAME = "thisGame"
    const val CATEGORY_THIS_GAME_DISPLAY_AND_INPUT = "thisGameDisplayAndInput"
    const val CATEGORY_BUTTON_PRESSES = "buttonPresses"
    const val PLACEHOLDER_SEND_FEEDBACK = "send_feedback"
    const val CHECK_FOR_UPDATES_KEY = "checkForUpdates"
    const val CHECK_UPDATES_NOW_KEY = "check_updates_now"
    const val EXPORT_BACKUP_KEY = "export_backup"
    const val IMPORT_BACKUP_KEY = "import_backup"
    const val SAVED_BACKEND = "savedBackend"
    const val LAST_PARAMS_PREFIX = "last_params_"
    const val STATE_PREFS_NAME = "state"
    const val ORIENTATION_KEY = "orientation"
    const val ARROW_KEYS_KEY_SUFFIX = "ArrowKeys"
    const val LIMIT_DPI_KEY = "limitDpi"
    const val KEYBOARD_BORDERS_KEY = "keyboardBorders"
    const val BRIDGES_SHOW_H_KEY = "bridgesShowH"
    const val UNEQUAL_SHOW_H_KEY = "unequalShowH"
    const val LATIN_SHOW_M_KEY = "latinShowM"
    const val FULLSCREEN_KEY = "fullscreen"
    const val STAY_AWAKE_KEY = "stayAwake"
    const val UNDO_REDO_KBD_KEY = "undoRedoOnKeyboard"
    const val UNDO_REDO_KBD_DEFAULT = true
    const val LONG_PRESS_TIMEOUT = "longPressTimeout"
    const val MOUSE_LONG_PRESS_KEY = "extMouseLongPress"
    const val MOUSE_BACK_KEY = "extMouseBackKey"
    //const val PATTERN_SHOW_LENGTHS_KEY = "patternShowLengths"
    const val COMPLETED_PROMPT_KEY = "completedPrompt"
    const val VICTORY_FLASH_KEY = "victoryFlash"
    const val CONTROLS_REMINDERS_KEY = "controlsReminders"
    const val OLD_PUZZLESGEN_LAST_UPDATE = "puzzlesgen_last_update"
    const val SAVED_COMPLETED_PREFIX = "savedCompleted_"
    const val SAVED_GAME_PREFIX = "savedGame_"
    const val SAVED_TIMER_PREFIX = "savedTimer_"
    const val SAVED_USED_SOLVE_PREFIX = "savedUsedSolve_"
    const val SAVED_USED_RESTART_PREFIX = "savedUsedRestart_"
    const val SWAP_L_R_PREFIX = "swap_l_r_"
    const val UNDO_NEW_GAME_SEEN = "undoNewGameSeen"
    const val REDO_NEW_GAME_SEEN = "redoNewGameSeen"
    const val LATIN_M_UNDO_SEEN = "latinMUndoSeen"
    const val PUZZLESGEN_CLEANUP_DONE = "puzzlesgen_cleanup_done"
    const val AUTO_ORIENT = "autoOrient"
    const val AUTO_ORIENT_DEFAULT = true
    const val NIGHT_MODE_KEY = "nightMode"
    const val AMOLED_BLACK_KEY = "amoledBlack"
    const val SHOW_SOLVE_TIMER_KEY = "showSolveTimer"
    const val SHOW_BEST_TIME_KEY = "showBestTime"
    const val SHOW_COMPLETION_BADGES_KEY = "showCompletionBadges"
    /** Preset progression (v0.7.0): chooser taps deal the next unsolved preset. */
    const val PRESET_PROGRESSION_KEY = "presetProgression"
    /** Home dashboard (v0.8.0): the dashboard is the app's home screen. */
    const val HOME_DASHBOARD_KEY = "homeDashboard"
    /** Wide shell (v0.8.0): which side the tab sidebar stands on — "left" or "right". */
    const val SIDEBAR_SIDE_KEY = "sidebarSide"
    /** Dashboard (v0.8.0): per-slot preset params, written at save time. */
    const val SAVED_PARAMS_PREFIX = "savedParams_"
    /** Dashboard (v0.8.0): per-slot last-played stamp (epoch ms), written at save time. */
    const val SAVED_LAST_PLAYED_PREFIX = "savedLastPlayed_"
    /** Dashboard (v0.8.0): legit solves per day, written at solve time. */
    const val SOLVE_DAY_COUNT_PREFIX = "solveDayCount_"
    /** Dashboard (v0.8.0): fastest legit solve per day, written at solve time. */
    const val SOLVE_DAY_BEST_PREFIX = "solveDayBest_"
    const val BEST_TIME_PREFIX = "bestTime_"
    /** Favorite presets (v0.7.0): Boolean true in the state store, keyed exactly like best times. */
    const val FAVORITE_PRESET_PREFIX = "favoritePreset_"
    const val STARRED_PREFIX = "starred_"
    const val DAILY_COMPLETE_PREFIX = "daily_complete"
    /** Per-puzzle totals for the stats screen: solve count and summed solve time, by backend. */
    const val SOLVE_COUNT_PREFIX = "solveCount_"
    const val TOTAL_TIME_PREFIX = "totalTime_"
    const val SEEN_NIGHT_MODE = "seenNightMode"
    const val SEEN_NIGHT_MODE_SETTING = "seenNightModeSetting"
}