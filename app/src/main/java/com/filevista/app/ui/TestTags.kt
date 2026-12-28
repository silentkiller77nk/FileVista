package com.filevista.app.ui

object TestTags {
    // Navigation
    const val BOTTOM_NAV = "bottom_nav"
    const val NAV_HOME = "nav_home"
    const val NAV_FILES = "nav_files"
    const val NAV_BUSINESS = "nav_business"
    const val NAV_FAVORITES = "nav_favorites"
    const val NAV_PROFILE = "nav_profile"

    // Business Studio
    const val BUSINESS_SCREEN = "business_screen"

    // Plans & Subscriptions
    const val PLANS_SCREEN = "plans_screen"

    // Home
    const val HOME_SCREEN = "home_screen"
    const val HOME_SEARCH_BUTTON = "home_search_button"
    const val HOME_SEARCH_FIELD = "home_search_field"
    const val HOME_SEARCH_CLEAR = "home_search_clear"
    const val HOME_HERO_CARD = "home_hero_card"
    const val HOME_OPEN_FILE_BUTTON = "home_open_file_button"
    const val HOME_BROWSE_BUTTON = "home_browse_button"
    const val HOME_CLEAR_RECENT_BUTTON = "home_clear_recent_button"
    const val HOME_SEE_ALL_BUTTON = "home_see_all_button"
    const val HOME_EMPTY_RECENTS = "home_empty_recents"
    fun categoryCard(categoryName: String) = "category_card_$categoryName"

    // Files
    const val FILES_SCREEN = "files_screen"
    const val FILES_ADD_BUTTON = "files_add_button"
    const val FILES_CLEAR_BUTTON = "files_clear_button"
    const val FILES_SEARCH_FIELD = "files_search_field"
    const val FILES_SEARCH_CLEAR = "files_search_clear"
    const val FILES_SORT_BUTTON = "files_sort_button"
    const val FILES_SORT_MENU = "files_sort_menu"
    fun filesSortOption(orderName: String) = "files_sort_$orderName"
    fun filesCategoryChip(categoryName: String) = "files_chip_$categoryName"
    const val FILES_LIST = "files_list"
    const val FILES_EMPTY_STATE = "files_empty_state"
    const val FILES_CHOOSE_BUTTON = "files_choose_button"
    const val FILES_CLEAR_FILTERS_BUTTON = "files_clear_filters_button"

    // FileCard
    fun fileCard(name: String) = "file_card_$name"
    fun fileCardFavorite(name: String) = "file_card_favorite_$name"
    fun fileCardRemove(name: String) = "file_card_remove_$name"

    // Favorites
    const val FAVORITES_SCREEN = "favorites_screen"
    const val FAVORITES_LIST = "favorites_list"
    const val FAVORITES_EMPTY_STATE = "favorites_empty_state"
    const val FAVORITES_BROWSE_BUTTON = "favorites_browse_button"

    // Profile
    const val PROFILE_SCREEN = "profile_screen"
    const val PROFILE_RECENT_COUNT = "profile_recent_count"
    const val PROFILE_FAVORITES_COUNT = "profile_favorites_count"
    const val PROFILE_THEME_SYSTEM = "profile_theme_system"
    const val PROFILE_THEME_LIGHT = "profile_theme_light"
    const val PROFILE_THEME_DARK = "profile_theme_dark"
    const val PROFILE_CLEAR_RECENTS_BUTTON = "profile_clear_recents_button"
    const val PROFILE_CLEAR_FAVORITES_BUTTON = "profile_clear_favorites_button"
    const val PROFILE_WIPE_ALL_BUTTON = "profile_wipe_all_button"

    // Preview
    const val PREVIEW_SCREEN = "preview_screen"
    const val PREVIEW_BACK_BUTTON = "preview_back_button"
    const val PREVIEW_EDIT_BUTTON = "preview_edit_button"
    const val PREVIEW_FAVORITE_BUTTON = "preview_favorite_button"
    const val PREVIEW_INFO_BUTTON = "preview_info_button"
    const val PREVIEW_LOADING = "preview_loading"
    const val PREVIEW_ERROR = "preview_error"
    const val PREVIEW_RETRY_BUTTON = "preview_retry_button"
    const val PREVIEW_TEXT = "preview_text"
    const val PREVIEW_MARKDOWN = "preview_markdown"
    const val PREVIEW_CSV_TABLE = "preview_csv_table"
    const val PREVIEW_XLSX_TABLE = "preview_xlsx_table"
    const val PREVIEW_DOCX = "preview_docx"
    const val PREVIEW_PPTX = "preview_pptx"
    const val PREVIEW_IMAGE = "preview_image"
    const val PREVIEW_PDF = "preview_pdf"
    const val PREVIEW_PDF_PREV_PAGE = "preview_pdf_prev_page"
    const val PREVIEW_PDF_NEXT_PAGE = "preview_pdf_next_page"
    const val PREVIEW_PDF_PAGE_LABEL = "preview_pdf_page_label"
    const val PREVIEW_ZOOM_IN = "preview_zoom_in"
    const val PREVIEW_ZOOM_OUT = "preview_zoom_out"
    const val PREVIEW_ZOOM_LABEL = "preview_zoom_label"
    const val PREVIEW_INFO_DIALOG = "preview_info_dialog"

    // Editor
    const val EDITOR_SCREEN = "editor_screen"
    const val EDITOR_BACK_BUTTON = "editor_back_button"
    const val EDITOR_UNDO_BUTTON = "editor_undo_button"
    const val EDITOR_REDO_BUTTON = "editor_redo_button"
    const val EDITOR_MARKDOWN_TOGGLE = "editor_markdown_toggle"
    const val EDITOR_MARKDOWN_PREVIEW = "editor_markdown_preview"
    const val EDITOR_TEXT_FIELD = "editor_text_field"
    const val EDITOR_SAVE_BUTTON = "editor_save_button"
    const val EDITOR_SAVE_AS_BUTTON = "editor_save_as_button"
    const val EDITOR_CANCEL_BUTTON = "editor_cancel_button"
    const val EDITOR_ERROR_TEXT = "editor_error_text"
    const val EDITOR_LOADING = "editor_loading"
    const val EDITOR_LOAD_ERROR = "editor_load_error"
    const val EDITOR_RETRY_BUTTON = "editor_retry_button"
    const val EDITOR_OVERWRITE_DIALOG = "editor_overwrite_dialog"
    const val EDITOR_SAVE_AS_DIALOG = "editor_save_as_dialog"
    const val EDITOR_DISCARD_DIALOG = "editor_discard_dialog"

    // Shared dialog actions
    const val DIALOG_CONFIRM_BUTTON = "dialog_confirm_button"
    const val DIALOG_DISMISS_BUTTON = "dialog_dismiss_button"
}
