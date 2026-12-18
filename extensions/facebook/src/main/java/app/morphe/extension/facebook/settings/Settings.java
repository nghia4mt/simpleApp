package app.morphe.extension.facebook.settings;

import app.morphe.extension.facebook.download.DownloadQuality;
import app.morphe.extension.facebook.download.SaveTo;
import app.morphe.extension.facebook.download.SendLink;
import app.morphe.extension.facebook.feed.PostAge;
import app.morphe.extension.facebook.feed.ReactionCeiling;
import app.morphe.extension.facebook.feed.SeenPosts;
import app.morphe.extension.shared.settings.BaseSettings;
import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.EnumSetting;
import app.morphe.extension.shared.settings.StringSetting;

/**
 * Minimal Facebook settings for simpleApp.
 * Only the 6 core features (Remove ads, Download any video, Download any story,
 * Download any photo, Block trackers, View stories anonymously) are enabled by default.
 */
@SuppressWarnings("unused")
public final class Settings extends BaseSettings {
    private Settings() {
    }

    // --- 1. Remove ads (enabled by default) ---
    public static final BooleanSetting HIDE_SPONSORED_POSTS =
            new BooleanSetting("facebook_hide_sponsored_posts", true);
    public static final BooleanSetting HIDE_PROMOTED_POSTS =
            new BooleanSetting("facebook_hide_promoted_posts", true);
    public static final BooleanSetting HIDE_SPONSORED_STORIES =
            new BooleanSetting("facebook_hide_sponsored_stories", true);
    public static final BooleanSetting HIDE_SPONSORED_REELS =
            new BooleanSetting("facebook_hide_sponsored_reels", true);
    public static final BooleanSetting HIDE_SPONSORED_SEARCH_RESULTS =
            new BooleanSetting("facebook_hide_sponsored_search_results", true);
    public static final BooleanSetting HIDE_SPONSORED_PROFILE_POSTS =
            new BooleanSetting("facebook_hide_sponsored_profile_posts", true);
    public static final BooleanSetting HIDE_SPONSORED_MARKETPLACE_LISTINGS =
            new BooleanSetting("facebook_hide_sponsored_marketplace_listings", true);

    // --- 2. Download any video (enabled by default) ---
    public static final BooleanSetting DOWNLOAD_VIDEOS =
            new BooleanSetting("facebook_download_videos", true);
    public static final BooleanSetting DOWNLOAD_REELS =
            new BooleanSetting("facebook_download_reels", true);
    public static final BooleanSetting SHOW_REEL_DOWNLOAD_BUTTON =
            new BooleanSetting("facebook_show_reel_download_button", true);
    public static final BooleanSetting QUEUE_REEL_SAVES =
            new BooleanSetting("facebook_queue_reel_saves", false);
    public static final BooleanSetting COPY_REEL_CAPTION =
            new BooleanSetting("facebook_copy_reel_caption", false);

    // --- 3. Download any story (enabled by default) ---
    public static final BooleanSetting DOWNLOAD_STORIES =
            new BooleanSetting("facebook_download_stories", true);
    public static final BooleanSetting SAVE_STORY_PHOTOS =
            new BooleanSetting("facebook_save_story_photos", true);

    // --- 4. Download any photo (enabled by default) ---
    public static final BooleanSetting DOWNLOAD_PHOTOS =
            new BooleanSetting("facebook_download_photos", true);
    public static final BooleanSetting POST_MENU_PHOTO_SAVE =
            new BooleanSetting("facebook_post_menu_photo_save", true);
    public static final BooleanSetting MARKETPLACE_PHOTO_SAVE =
            new BooleanSetting("facebook_marketplace_photo_save", true);
    public static final BooleanSetting POST_MENU_PHOTO_SEARCH =
            new BooleanSetting("facebook_post_menu_photo_search", false);
    public static final BooleanSetting COPY_FEED_PHOTOS =
            new BooleanSetting("facebook_copy_feed_photos", false);

    // --- 5. Block trackers (enabled by default) ---
    public static final BooleanSetting HOLD_ANALYTICS_UPLOADS =
            new BooleanSetting("facebook_hold_analytics_uploads", true);
    public static final BooleanSetting HOLD_CAMERA_ROLL_PROCESSING =
            new BooleanSetting("facebook_hold_camera_roll_processing", true);
    public static final BooleanSetting HOLD_MOTION_SENSORS =
            new BooleanSetting("facebook_hold_motion_sensors", true);

    // --- 6. View stories anonymously (enabled by default) ---
    public static final BooleanSetting VIEW_STORIES_ANONYMOUSLY =
            new BooleanSetting("facebook_view_stories_anonymously", true);
    public static final BooleanSetting MARK_STORIES_SEEN =
            new BooleanSetting("facebook_mark_stories_seen", false);

    // --- Download configuration ---
    public static final EnumSetting<SaveTo> SAVE_TO =
            new EnumSetting<>("facebook_save_to", SaveTo.MOVIES_AND_PICTURES);
    public static final StringSetting SAVE_STORAGE =
            new StringSetting("facebook_save_storage", "primary");
    public static final StringSetting SAVE_FOLDER =
            new StringSetting("facebook_save_folder", "");
    public static final StringSetting VIDEO_SUBFOLDER =
            new StringSetting("facebook_video_subfolder", "");
    public static final StringSetting PHOTO_SUBFOLDER =
            new StringSetting("facebook_photo_subfolder", "");
    public static final EnumSetting<DownloadQuality> DOWNLOAD_QUALITY =
            new EnumSetting<>("facebook_download_quality", DownloadQuality.BEST);
    public static final BooleanSetting DOWNLOAD_QUALITY_ASK =
            new BooleanSetting("facebook_download_quality_ask", false);
    public static final BooleanSetting DOWNLOAD_COMPATIBLE =
            new BooleanSetting("facebook_download_compatible", false);
    public static final BooleanSetting DOWNLOAD_CONVERT =
            new BooleanSetting("facebook_download_convert", false);
    public static final BooleanSetting DOWNLOAD_QUIET =
            new BooleanSetting("facebook_download_quiet", false);
    public static final StringSetting FILENAME_TEMPLATE =
            new StringSetting("facebook_filename_template", "");
    public static final StringSetting PHOTO_FILENAME_TEMPLATE =
            new StringSetting("facebook_photo_filename_template", "");
    public static final EnumSetting<SendLink.Action> DOWNLOAD_ACTION =
            new EnumSetting<>("facebook_download_action", SendLink.Action.SAVE);
    public static final StringSetting SEND_TO_APP =
            new StringSetting("facebook_send_to_app", "");
    public static final BooleanSetting ASK_BEFORE_DOWNLOAD =
            new BooleanSetting("facebook_ask_before_download", false);
    public static final BooleanSetting OPEN_IN_ANOTHER_APP =
            new BooleanSetting("facebook_open_in_another_app", false);
    public static final BooleanSetting POST_MENU_DOWNLOAD_FIRST =
            new BooleanSetting("facebook_post_menu_download_first", true);
    public static final BooleanSetting SAVE_FILES_TO_DOWNLOADS =
            new BooleanSetting("facebook_save_files_to_downloads", false);
    public static final BooleanSetting CLIPBOARD_DOWNLOAD =
            new BooleanSetting("facebook_clipboard_download", false);
    public static final BooleanSetting POST_DOWNLOAD_BUTTON =
            new BooleanSetting("facebook_post_download_button", false);

    // --- Unused FeedFilter / Marketplace / UI flags kept false for minimal behavior ---
    public static final BooleanSetting HIDE_SUGGESTED_POSTS =
            new BooleanSetting("facebook_hide_suggested_posts", false);
    public static final BooleanSetting HIDE_SUGGESTED_FOR_YOU =
            new BooleanSetting("facebook_hide_suggested_for_you", false);
    public static final BooleanSetting HIDE_SUGGESTED_GROUPS =
            new BooleanSetting("facebook_hide_suggested_groups", false);
    public static final BooleanSetting HIDE_PEOPLE_YOU_MAY_KNOW =
            new BooleanSetting("facebook_hide_people_you_may_know", false);
    public static final BooleanSetting HIDE_FEED_REELS =
            new BooleanSetting("facebook_hide_feed_reels", false);
    public static final BooleanSetting HIDE_REELS_ROW_TITLE =
            new BooleanSetting("facebook_hide_reels_row_title", false);
    public static final BooleanSetting HIDE_TOP_STORIES_TRAY =
            new BooleanSetting("facebook_hide_top_stories_tray", false);
    public static final BooleanSetting HIDE_STORIES_BETWEEN_POSTS =
            new BooleanSetting("facebook_hide_stories_between_posts", false);
    public static final BooleanSetting HIDE_STORIES_YOU_MIGHT_LIKE =
            new BooleanSetting("facebook_hide_stories_you_might_like", false);
    public static final BooleanSetting HIDE_META_AI_FEED_UNITS =
            new BooleanSetting("facebook_hide_meta_ai_feed_units", false);
    public static final BooleanSetting HIDE_AI_CHARACTER_POSTS =
            new BooleanSetting("facebook_hide_ai_character_posts", false);
    public static final BooleanSetting HIDE_AI_DETECTED_POSTS =
            new BooleanSetting("facebook_hide_ai_detected_posts", false);
    public static final BooleanSetting HIDE_AI_LABELLED_POSTS =
            new BooleanSetting("facebook_hide_ai_labelled_posts", false);
    public static final BooleanSetting HIDE_BACKGROUND_POSTS =
            new BooleanSetting("facebook_hide_background_posts", false);
    public static final BooleanSetting HIDE_FEED_FRIEND_REQUESTS =
            new BooleanSetting("facebook_hide_feed_friend_requests", false);
    public static final BooleanSetting HIDE_FEED_MEMORIES =
            new BooleanSetting("facebook_hide_feed_memories", false);
    public static final BooleanSetting HIDE_FRIENDS_LOCATIONS =
            new BooleanSetting("facebook_hide_friends_locations", false);
    public static final BooleanSetting HIDE_GROUP_POSTS =
            new BooleanSetting("facebook_hide_group_posts", false);
    public static final BooleanSetting HIDE_GROUP_POSTS_NOT_JOINED =
            new BooleanSetting("facebook_hide_group_posts_not_joined", false);
    public static final BooleanSetting HIDE_HOME_COMPOSER =
            new BooleanSetting("facebook_hide_home_composer", false);
    public static final BooleanSetting HIDE_LINK_POSTS =
            new BooleanSetting("facebook_hide_link_posts", false);
    public static final BooleanSetting HIDE_MARKETPLACE_FEED =
            new BooleanSetting("facebook_hide_marketplace_feed", false);
    public static final BooleanSetting HIDE_OTHER_LANGUAGES =
            new BooleanSetting("facebook_hide_other_languages", false);
    public static final BooleanSetting HIDE_PAGE_POSTS =
            new BooleanSetting("facebook_hide_page_posts", false);
    public static final BooleanSetting HIDE_PHOTO_POSTS =
            new BooleanSetting("facebook_hide_photo_posts", false);
    public static final BooleanSetting HIDE_POSTS_FROM_SOURCES =
            new BooleanSetting("facebook_hide_posts_from_sources", false);
    public static final BooleanSetting HIDE_POSTS_WITH_WORDS =
            new BooleanSetting("facebook_hide_posts_with_words", false);
    public static final BooleanSetting HIDE_REPOSTS =
            new BooleanSetting("facebook_hide_reposts", false);
    public static final BooleanSetting HIDE_VIDEO_POSTS =
            new BooleanSetting("facebook_hide_video_posts", false);
    public static final BooleanSetting ONLY_FRIENDS_POSTS =
            new BooleanSetting("facebook_only_friends_posts", false);
    public static final BooleanSetting LINK_POSTS_ON_FEED =
            new BooleanSetting("facebook_link_posts_on_feed", false);
    public static final BooleanSetting POST_WORDS_ON_FEED =
            new BooleanSetting("facebook_post_words_on_feed", false);
    public static final BooleanSetting POST_WORDS_IN_PICTURES =
            new BooleanSetting("facebook_post_words_in_pictures", false);
    public static final BooleanSetting POST_WORDS_WHOLE_WORDS =
            new BooleanSetting("facebook_post_words_whole_words", false);
    public static final StringSetting HIDDEN_WORDS =
            new StringSetting("facebook_hidden_words", "");
    public static final StringSetting KEPT_WORDS =
            new StringSetting("facebook_kept_words", "");
    public static final StringSetting HIDDEN_SOURCES =
            new StringSetting("facebook_hidden_sources", "");
    public static final StringSetting HIDDEN_FEED_TYPES =
            new StringSetting("facebook_hidden_feed_types", "");
    public static final EnumSetting<ReactionCeiling> HIDE_POSTS_OVER_REACTIONS =
            new EnumSetting<>("facebook_hide_posts_over_reactions", ReactionCeiling.OFF);
    public static final EnumSetting<PostAge> HIDE_POSTS_OLDER_THAN =
            new EnumSetting<>("facebook_hide_posts_older_than", PostAge.OFF);
    public static final BooleanSetting HIDE_EBAY_MARKETPLACE_LISTINGS =
            new BooleanSetting("facebook_hide_ebay_marketplace_listings", false);
    public static final BooleanSetting HIDE_SHIPPED_MARKETPLACE_LISTINGS =
            new BooleanSetting("facebook_hide_shipped_marketplace_listings", false);
    public static final BooleanSetting MARKETPLACE_ADVANCED_SEARCH =
            new BooleanSetting("facebook_marketplace_advanced_search", false);
    public static final BooleanSetting MARKETPLACE_FILTERS_BUTTON =
            new BooleanSetting("facebook_marketplace_filters_button", false);
    public static final BooleanSetting MARKETPLACE_LISTING_DATE =
            new BooleanSetting("facebook_marketplace_listing_date", false);
    public static final BooleanSetting FEED_VIDEO_CAST_BUTTON =
            new BooleanSetting("facebook_feed_video_cast_button", false);
    public static final BooleanSetting REEL_CAST_BUTTON =
            new BooleanSetting("facebook_reel_cast_button", false);
    public static final BooleanSetting HIDE_SEEN_POSTS =
            new BooleanSetting("facebook_hide_seen_posts", false);
    public static final EnumSetting<SeenPosts.Keep> SEEN_POSTS_KEEP =
            new EnumSetting<>("facebook_seen_posts_keep", SeenPosts.Keep.SEVEN_DAYS);
    public static final BooleanSetting SEEN_POSTS_COME_BACK_ONCE =
            new BooleanSetting("facebook_seen_posts_come_back_once", false);
    public static final StringSetting KEPT_LANGUAGES =
            new StringSetting("facebook_kept_languages", "");
}
