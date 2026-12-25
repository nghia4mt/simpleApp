package app.morphe.extension.tiktok.feedfilter;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.settings.preference.categories.FeedFilterPreferenceCategory;
import com.ss.android.ugc.aweme.feed.model.Aweme;
import com.ss.android.ugc.aweme.feed.model.AwemeRawAd;
import com.ss.android.ugc.aweme.feed.model.FeedItemList;
import com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel;
import com.ss.android.ugc.aweme.follow.presenter.FollowFeed;
import com.ss.android.ugc.aweme.follow.presenter.FollowFeedList;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AdsFilterAndFeedAdsTest {

    @BeforeClass
    public static void initFakeContext() {
        Map<String, Object> store = new HashMap<>();
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                SharedPreferences.Editor.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.Editor.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "putBoolean":
                        case "putString":
                        case "putInt":
                        case "putLong":
                        case "putFloat":
                            store.put((String) args[0], args[1]);
                            return proxy;
                        case "remove":
                            store.remove((String) args[0]);
                            return proxy;
                        case "clear":
                            store.clear();
                            return proxy;
                        case "commit":
                            return true;
                        default:
                            return null;
                    }
                }
        );
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "edit":
                            return editor;
                        case "getBoolean":
                        case "getString":
                        case "getInt":
                        case "getLong":
                        case "getFloat":
                            return store.containsKey(args[0]) ? store.get(args[0]) : args[1];
                        case "contains":
                            return store.containsKey(args[0]);
                        case "getAll":
                            return new HashMap<>(store);
                        default:
                            return null;
                    }
                }
        );
        Context fakeContext = new ContextWrapper(null) {
            @Override
            public Context getApplicationContext() {
                return this;
            }

            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return prefs;
            }

            @Override
            public String getPackageName() {
                return "com.zhiliaoapp.musically";
            }

            @Override
            public ApplicationInfo getApplicationInfo() {
                ApplicationInfo info = new ApplicationInfo();
                info.packageName = "com.zhiliaoapp.musically";
                info.processName = "com.zhiliaoapp.musically";
                return info;
            }
        };
        Utils.setContext(fakeContext);
    }

    @Before
    public void setUp() {
        BooleanSetting.privateSetValue(Settings.REMOVE_ADS, Boolean.TRUE);
        BooleanSetting.privateSetValue(Settings.HIDE_PAID_PARTNERSHIP, Boolean.FALSE);
        BooleanSetting.privateSetValue(Settings.HIDE_PROMOTIONAL_MUSIC, Boolean.FALSE);
        FeedItemsFilter.resetDiagnosticsForTests();
    }

    @After
    public void tearDown() {
        BooleanSetting.privateSetValue(Settings.REMOVE_ADS, Boolean.TRUE);
        BooleanSetting.privateSetValue(Settings.HIDE_PAID_PARTNERSHIP, Boolean.FALSE);
        BooleanSetting.privateSetValue(Settings.HIDE_PROMOTIONAL_MUSIC, Boolean.FALSE);
    }

    @Test
    public void adsFilterDetectsAllVerifiedAdSignalsAndKeepsOrganicVideos() {
        AdsFilter filter = new AdsFilter();

        TestAweme organic = new TestAweme("organic-1");
        assertFalse(filter.getFiltered(organic));

        TestAweme directAd = new TestAweme("ad-1");
        directAd.ad = true;
        assertTrue(filter.getFiltered(directAd));

        TestAweme softAd = new TestAweme("ad-2");
        softAd.softAd = true;
        assertTrue(filter.getFiltered(softAd));

        TestAweme rawAd = new TestAweme("ad-3");
        rawAd.rawAd = new AwemeRawAd();
        assertTrue(filter.getFiltered(rawAd));

        TestAweme thirdPartyAd = new TestAweme("ad-4");
        thirdPartyAd.thirdPartyAd = true;
        assertTrue(filter.getFiltered(thirdPartyAd));

        TestAweme promoMusic = new TestAweme("ad-5");
        promoMusic.promoMusic = true;
        assertTrue(filter.getFiltered(promoMusic));

        TestAweme pseudoIncomplete = new TestAweme("organic-2");
        pseudoIncomplete.commerceVideoAuthInfo = new TestCommerceInfo(true, null, false);
        assertFalse("isPseudoAd without pseudoAdData must not be treated as an ad",
                filter.getFiltered(pseudoIncomplete));

        TestAweme pseudoComplete = new TestAweme("ad-6");
        pseudoComplete.commerceVideoAuthInfo = new TestCommerceInfo(true, new Object(), false);
        assertTrue(filter.getFiltered(pseudoComplete));

        TestAweme lemon8 = new TestAweme("ad-7");
        lemon8.cardInsertInfo = new TestCardInsertInfo(AdsFilter.LEMON8_CARD_TYPE);
        assertTrue(filter.getFiltered(lemon8));

        TestAweme paidPartnership = new TestAweme("ad-8");
        paidPartnership.commerceVideoAuthInfo = new TestCommerceInfo(false, null, true);
        assertTrue(filter.getFiltered(paidPartnership));

        TestAweme commercialInfo = new TestAweme("ad-9");
        commercialInfo.commercialVideoInfo = "{\"type\":\"sponsored\"}";
        assertTrue(filter.getFiltered(commercialInfo));

        TestAweme sponsoredLive = new TestAweme("ad-10");
        sponsoredLive.newLiveRoomData = new TestLiveRoom(1001L, new Object(), "Sponsored");
        assertTrue(filter.getFiltered(sponsoredLive));

        TestAweme normalLive = new TestAweme("live-1");
        normalLive.newLiveRoomData = new TestLiveRoom(1002L, new Object(), null);
        assertFalse(filter.getFiltered(normalLive));
    }

    @Test
    public void filterAdsOnReadRemovesAdsFromHomeFeedAndHandlesImmutableLists() {
        TestAweme organic1 = new TestAweme("org-1");
        TestAweme sponsored = new TestAweme("ad-1");
        sponsored.ad = true;
        TestAweme organic2 = new TestAweme("org-2");

        FeedItemList feedList = new FeedItemList();
        feedList.items = new ArrayList<>(Arrays.asList(organic1, sponsored, organic2));

        FeedItemsFilter.filterAdsOnRead(feedList);
        assertEquals(Arrays.asList(organic1, organic2), feedList.items);

        FeedItemList immutableList = new FeedItemList();
        immutableList.items = Collections.unmodifiableList(Arrays.asList(organic1, sponsored));
        FeedItemsFilter.filterAdsOnRead(immutableList);
        assertEquals(Collections.singletonList(organic1), immutableList.items);
    }

    @Test
    public void filterAdsOnReadSparesProfileListsAndFailsOpenOnNull() {
        FeedItemsFilter.filterAdsOnRead(null);
        FeedItemList nullItems = new FeedItemList();
        FeedItemsFilter.filterAdsOnRead(nullItems);

        TestAweme sponsored = new TestAweme("ad-profile");
        sponsored.ad = true;
        FeedItemList profileList = new FeedItemList();
        profileList.dataUserId = "user-123";
        profileList.items = new ArrayList<>(Collections.singletonList(sponsored));

        FeedItemsFilter.filterAdsOnRead(profileList);
        assertEquals(1, profileList.items.size());
    }

    @Test
    public void toggleOffDisablesAdRemovalAndRespectsSecondarySwitches() {
        TestAweme directAd = new TestAweme("ad-1");
        directAd.ad = true;
        TestAweme paidPartnership = new TestAweme("paid-1");
        paidPartnership.commerceVideoAuthInfo = new TestCommerceInfo(false, null, true);
        TestAweme promoMusic = new TestAweme("music-1");
        promoMusic.promoMusic = true;
        TestAweme organic = new TestAweme("org-1");

        BooleanSetting.privateSetValue(Settings.REMOVE_ADS, Boolean.FALSE);

        FeedItemList feedList = new FeedItemList();
        feedList.items = new ArrayList<>(Arrays.asList(directAd, paidPartnership, promoMusic, organic));
        FeedItemsFilter.filterAdsOnRead(feedList);
        assertEquals(4, feedList.items.size());

        BooleanSetting.privateSetValue(Settings.HIDE_PAID_PARTNERSHIP, Boolean.TRUE);
        FeedItemsFilter.filterAdsOnRead(feedList);
        assertEquals(Arrays.asList(directAd, promoMusic, organic), feedList.items);

        BooleanSetting.privateSetValue(Settings.HIDE_PROMOTIONAL_MUSIC, Boolean.TRUE);
        FeedItemsFilter.filterAdsOnRead(feedList);
        assertEquals(Arrays.asList(directAd, organic), feedList.items);
    }

    @Test
    public void followFriendsAndInsertionRoutesFilterAdsOnly() {
        TestAweme organic = new TestAweme("org-1");
        TestAweme ad = new TestAweme("ad-1");
        ad.rawAd = new AwemeRawAd();

        FollowFeed organicFollow = new FollowFeed();
        organicFollow.aweme = organic;
        FollowFeed adFollow = new FollowFeed();
        adFollow.aweme = ad;

        FollowFeedList followList = new FollowFeedList();
        followList.mItems = new ArrayList<>(Arrays.asList(organicFollow, adFollow));
        FeedItemsFilter.filterFollowAds(followList);
        assertEquals(Collections.singletonList(organicFollow), followList.mItems);

        TestFriendsResponse friendsResponse = new TestFriendsResponse(
                new ArrayList<>(Arrays.asList(new TestFriendsEntry(organic), new TestFriendsEntry(ad))));
        FeedItemsFilter.filterFriendsAds(friendsResponse);
        assertEquals(1, friendsResponse.friendFeedData.size());
        assertSame(organic, ((TestFriendsEntry) friendsResponse.friendFeedData.get(0)).aweme);

        TestRepostResponse repostResponse = new TestRepostResponse(
                new ArrayList<>(Arrays.asList(new TestFriendsEntry(ad), new TestFriendsEntry(organic))));
        FeedItemsFilter.filterRepostAds(repostResponse);
        assertEquals(1, repostResponse.repostFeedData.size());
        assertSame(organic, ((TestFriendsEntry) repostResponse.repostFeedData.get(0)).aweme);

        BaseListFragmentPanel hotPanel = new BaseListFragmentPanel() {
            @Override
            public String getEventType() {
                return "homepage_hot";
            }
        };
        List<?> kept = FeedItemsFilter.filterInsertedFeedAds(
                hotPanel, 0, "golden_house", new ArrayList<>(Arrays.asList(organic, ad)));
        assertEquals(Collections.singletonList(organic), kept);

        BaseListFragmentPanel otherPanel = new BaseListFragmentPanel() {
            @Override
            public String getEventType() {
                return "others_homepage";
            }
        };
        List<Aweme> untouched = new ArrayList<>(Arrays.asList(organic, ad));
        assertSame(untouched, FeedItemsFilter.filterInsertedFeedAds(otherPanel, 0, "golden_house", untouched));
    }

    @Test
    public void topViewMidAdAndCacheRoutesFilterAdsSafely() {
        TestAweme organic = new TestAweme("org-1");
        TestAweme ad = new TestAweme("ad-1");
        ad.ad = true;

        List<Aweme> preloads = Collections.singletonList(ad);
        List<?> droppedPreloads = FeedItemsFilter.dropTopViewPreload(preloads);
        assertNotSame(preloads, droppedPreloads);
        assertTrue(droppedPreloads.isEmpty());

        assertTrue(FeedItemsFilter.dropMidAd(ad));
        assertFalse(FeedItemsFilter.shouldKeepAdOnlyNormalizedCache(ad));
        assertTrue(FeedItemsFilter.shouldKeepAdOnlyNormalizedCache(organic));
        assertFalse(FeedItemsFilter.shouldKeepAdOnlyChainedCache(ad));
        assertFalse(FeedItemsFilter.shouldKeepAdOnlyPlayLagCache(ad));
        assertFalse(FeedItemsFilter.shouldKeepAdOnlyReachBottomCache(ad));

        BooleanSetting.privateSetValue(Settings.REMOVE_ADS, Boolean.FALSE);
        assertSame(preloads, FeedItemsFilter.dropTopViewPreload(preloads));
        assertFalse(FeedItemsFilter.dropMidAd(ad));
        assertTrue(FeedItemsFilter.shouldKeepAdOnlyNormalizedCache(ad));
    }

    @Test
    public void searchAdsOnlyRemovesSearchAdsAndLeavesOrganicCards() {
        TestAweme organic = new TestAweme("org-1");
        TestAweme wrappedAd = new TestAweme("ad-1");
        wrappedAd.ad = true;

        TestSearchCard organicCard = new TestSearchCard(organic, false, null);
        TestSearchCard flagAdCard = new TestSearchCard(organic, true, null);
        TestSearchCard shapeAdCard = new TestSearchCard(null, false, new Object());
        TestSearchCard wrappedAdCard = new TestSearchCard(wrappedAd, false, null);

        TestSearchResult result = new TestSearchResult(
                new ArrayList<>(Arrays.asList(organicCard, flagAdCard, shapeAdCard, wrappedAdCard)));
        FeedItemsFilter.filterSearchAdsOnly(result);
        assertEquals(Collections.singletonList(organicCard), result.mItems);
    }

    @Test
    public void feedFilterCategoryIsAvailableWhenRemoveFeedAdsIsEnabled() {
        boolean prev = SettingsStatus.removeFeedAdsEnabled;
        try {
            SettingsStatus.removeFeedAdsEnabled = false;
            SettingsStatus.feedFilterEnabled = false;
            SettingsStatus.seenVideoFilterEnabled = false;
            assertFalse(FeedFilterPreferenceCategory.isAvailable());

            SettingsStatus.enableRemoveFeedAds();
            assertTrue(FeedFilterPreferenceCategory.isAvailable());
        } finally {
            SettingsStatus.removeFeedAdsEnabled = prev;
        }
    }

    private static final class TestAweme extends Aweme {
        private final String aid;
        boolean ad;
        boolean softAd;
        AwemeRawAd rawAd;
        boolean thirdPartyAd;
        boolean promoMusic;
        Object commerceVideoAuthInfo;
        Object cardInsertInfo;
        String commercialVideoInfo;
        Object newLiveRoomData;

        TestAweme(String aid) {
            this.aid = aid;
        }

        @Override public String getAid() { return aid; }
        @Override public int getAwemeType() { return 0; }
        @Override public boolean isAd() { return ad; }
        @Override public boolean isSoftAd() { return softAd; }
        @Override public AwemeRawAd getAwemeRawAd() { return rawAd; }
        @Override public boolean isWithPromotionalMusic() { return promoMusic; }
        @Override public long getLiveId() { return 0L; }
        @Override public boolean isLiveReplay() { return false; }
        @Override public String getLiveType() { return null; }
        @Override public String getShareUrl() { return null; }
        @Override public String getDesc() { return null; }
        @Override public List getTextExtra() { return null; }
        @Override public List getImageInfos() { return null; }
        @Override public String getItemDistributeSource() { return null; }

        public boolean is3rdAd() { return thirdPartyAd; }
        public Object getCommerceVideoAuthInfo() { return commerceVideoAuthInfo; }
        public Object getCardInsertInfo() { return cardInsertInfo; }
        public String getCommercialVideoInfo() { return commercialVideoInfo; }
        public Object getBrandContentAccounts() { return null; }
        public String getAnchorsExtras() { return null; }
    }

    private static final class TestCommerceInfo {
        final boolean isPseudoAd;
        final Object pseudoAdData;
        final boolean isBrandedContent;

        TestCommerceInfo(boolean isPseudoAd, Object pseudoAdData, boolean isBrandedContent) {
            this.isPseudoAd = isPseudoAd;
            this.pseudoAdData = pseudoAdData;
            this.isBrandedContent = isBrandedContent;
        }

        public boolean isPseudoAd() { return isPseudoAd; }
        public Object getPseudoAdData() { return pseudoAdData; }
        public boolean isBrandedContent() { return isBrandedContent; }
    }

    private static final class TestCardInsertInfo {
        final int cardType;

        TestCardInsertInfo(int cardType) {
            this.cardType = cardType;
        }

        public int getCardType() { return cardType; }
    }

    private static final class TestLiveRoom {
        public final long id;
        public final Object owner;
        public final TestBcToggleInfo bcToggleInfo;

        TestLiveRoom(long id, Object owner, String toggleText) {
            this.id = id;
            this.owner = owner;
            this.bcToggleInfo = toggleText == null ? null : new TestBcToggleInfo(toggleText);
        }
    }

    private static final class TestBcToggleInfo {
        public final String toggleText;

        TestBcToggleInfo(String toggleText) {
            this.toggleText = toggleText;
        }

        public String getToggleText() { return toggleText; }
    }

    private static final class TestFriendsEntry {
        public final Aweme aweme;

        TestFriendsEntry(Aweme aweme) {
            this.aweme = aweme;
        }
    }

    private static final class TestFriendsResponse {
        public List friendFeedData;

        TestFriendsResponse(List friendFeedData) {
            this.friendFeedData = friendFeedData;
        }
    }

    private static final class TestRepostResponse {
        public List repostFeedData;

        TestRepostResponse(List repostFeedData) {
            this.repostFeedData = repostFeedData;
        }
    }

    private static final class TestSearchResult {
        public List mItems;

        TestSearchResult(List mItems) {
            this.mItems = mItems;
        }
    }

    private static final class TestSearchCard {
        public final Aweme aweme;
        private final boolean adOrContainAd;
        public final Object multiAdCard;

        TestSearchCard(Aweme aweme, boolean adOrContainAd, Object multiAdCard) {
            this.aweme = aweme;
            this.adOrContainAd = adOrContainAd;
            this.multiAdCard = multiAdCard;
        }

        public boolean isAdOrContainAd() { return adOrContainAd; }
    }
}
