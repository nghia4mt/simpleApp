package app.morphe.patches.tiktok.feedfilter

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val BASE_LIST_FRAGMENT_PANEL_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/feed/panel/BaseListFragmentPanel;"
private const val AWEME_DESCRIPTOR = "Lcom/ss/android/ugc/aweme/feed/model/Aweme;"
private const val INSERT_CACHE_WHEN_PLAY_LAG_COMPONENT_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/feed/component/InsertCacheWhenPlayLagComponent;"
private const val REACH_BOTTOM_CACHE_COMPONENT_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/feed/component/ReachBottomCacheComponent;"
private const val SPLASH_AD_SERVICE_DESCRIPTOR =
    "Lcom/bytedance/ies/ugc/aweme/commercialize/splash/service/ISplashAdService;"
private const val PROFILE_AWEME_LIST_FRAGMENT_DESCRIPTOR =
    "Lcom/ss/android/ugc/profile/business/profile/tab/AwemeListFragmentImpl;"
private const val DETAIL_FRAGMENT_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/detail/ui/DetailFragment;"
private const val DETAIL_PAGE_ABILITY_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/detail/platform/IDetailPageAbility;"
private const val MID_AD_COMPONENT_DESCRIPTOR =
    "Lcom/ss/android/ugc/feed/platform/panel/midad/MidAdComponent;"
private const val USER_DESCRIPTOR = "Lcom/ss/android/ugc/aweme/profile/model/User;"

internal const val PROFILE_AD_RESPONSE_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/commercialize/profile/impl/ad/CommerceProfileAdResponse;"
internal const val SEARCH_MIX_FEED_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/search/pages/result/topsearch/core/model/SearchMixFeed;"
internal const val DYNAMIC_PATCH_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/discover/mixfeed/DynamicPatch;"
internal const val LYNX_SSR_INFO_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/search/pages/result/topsearch/core/model/LynxSSRInfo;"
internal const val SERIES_FEED_RESP_CLASS_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/minidrama/common/component/topfeed/common/arch/SeriesFeedResp;"
internal const val COLD_START_STORES = 5

internal object MainFeedResponseFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/feed/FeedApiService;",
    name = "fetchFeedList",
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;",
    custom = { method, classDef ->
        classDef.type == "Lcom/ss/android/ugc/aweme/feed/FeedApiService;" &&
            method.parameterTypes.size == 1
    },
)

internal fun Instruction.isTopViewPreloadHandoff(): Boolean =
    (opcode == Opcode.INVOKE_INTERFACE || opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
        getReference<MethodReference>()?.let { reference ->
            reference.definingClass == SPLASH_AD_SERVICE_DESCRIPTOR &&
                reference.parameterTypes == listOf("Ljava/util/List;")
        } == true

internal fun Instruction.isTopViewPreloadRead(): Boolean =
    opcode == Opcode.IGET_OBJECT &&
        getReference<FieldReference>()?.let { field ->
            field.definingClass == "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;" &&
                field.name == "preloadAds" && field.type == "Ljava/util/List;"
        } == true

internal object FeedApiFetchFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/feed/api/FeedApi;",
    returnType = "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;",
    custom = { method, _ ->
        method.parameterTypes.size == 1 && method.implementation?.instructions?.let { instructions ->
            instructions.any { it.isTopViewPreloadRead() } &&
                instructions.any { it.isTopViewPreloadHandoff() }
        } == true
    },
)

/**
 * The getter every consumer reads a main-feed response through. It keeps its real name on
 * supported builds (TikTok 48.2.1), so name plus shape is the contract.
 */
internal object FeedItemListGetItemsFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;",
    name = "getItems",
    returnType = "Ljava/util/List;",
    parameters = emptyList(),
)

internal object ProfileApiExecuteFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/services/ProfileDependentComponentImpl;",
    name = "apiExecuteGetJSONObject",
    returnType = "Ljava/lang/Object;",
    parameters = listOf(
        "I", "Ljava/lang/String;", "Ljava/lang/Class;", "Ljava/lang/String;", "L", "Z", "Ljava/lang/String;",
    ),
)

internal fun Instruction.isModelSetItems(): Boolean =
    opcode == Opcode.INVOKE_VIRTUAL &&
        getReference<MethodReference>()?.let { reference ->
            reference.name == "setItems" && reference.returnType == "V" &&
                reference.parameterTypes == listOf("Ljava/util/List;")
        } == true

internal fun Instruction.isModelDataRead(): Boolean =
    opcode == Opcode.IGET_OBJECT &&
        getReference<FieldReference>()?.let { field ->
            field.name == "mData" && field.type == "Ljava/lang/Object;"
        } == true

internal object OpenedListFillFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Ljava/util/List;", "J", "Z", "Ljava/lang/String;"),
    filters = listOf(
        fieldAccess(
            opcode = Opcode.IPUT_WIDE,
            definingClass = "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;",
            name = "maxCursor",
        ),
    ),
    custom = { method, _ ->
        method.implementation?.instructions?.let { instructions ->
            instructions.any { it.isModelSetItems() } && instructions.any { it.isModelDataRead() } &&
                instructions.any {
                    it.opcode == Opcode.IPUT_WIDE &&
                        it.getReference<FieldReference>()?.let { field ->
                            field.definingClass == "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;" &&
                                field.name == "maxCursor"
                        } == true
                }
        } == true
    },
)

internal object FollowFeedFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;",
    strings = listOf("feed"),
    custom = { method, _ ->
        method.parameterTypes.size >= 2 && method.implementation?.instructions?.any {
            it.getReference<MethodReference>()?.let { reference ->
                reference.definingClass == "Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;" &&
                    reference.name == "getItems"
            } == true
        } == true
    },
)

internal object FollowFeedListGetItemsFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;",
    name = "getItems",
    returnType = "Ljava/util/List;",
    parameters = emptyList(),
)

internal object FollowFeedPresenterPostProcessFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;"),
    filters = listOf(
        methodCall(
            definingClass = "Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;",
            name = "setInsertedResults",
        ),
    ),
    custom = { method, _ ->
        val references = method.implementation?.instructions
            ?.mapNotNull { it.getReference<MethodReference>() }
            ?: emptyList()
        references.any {
            it.definingClass == AWEME_DESCRIPTOR && it.name == "isAd"
        } && references.any {
            it.definingClass == "Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;" &&
                it.name == "setItems"
        } && references.any {
            it.definingClass == "Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;" &&
                it.name == "setInsertedResults"
        }
    },
)

internal object InsertedFeedItemsFingerprint : Fingerprint(
    definingClass = BASE_LIST_FRAGMENT_PANEL_DESCRIPTOR,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("I", "Ljava/lang/String;", "Ljava/util/List;"),
    custom = { method, _ ->
        val references = method.implementation?.instructions
            ?.mapNotNull { it.getReference<MethodReference>() }
            ?: emptyList()
        val payloadFactory = references.singleOrNull { reference ->
            reference.parameterTypes == listOf("I", "Ljava/lang/String;", "Ljava/util/List;") &&
                reference.returnType.startsWith("L")
        }

        payloadFactory != null && references.any { reference ->
            reference.definingClass == BASE_LIST_FRAGMENT_PANEL_DESCRIPTOR &&
                reference.parameterTypes == listOf(payloadFactory.returnType) &&
                reference.returnType == "V"
        }
    },
)

internal object FinalFeedInsertionFingerprint : Fingerprint(
    definingClass = BASE_LIST_FRAGMENT_PANEL_DESCRIPTOR,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    strings = listOf("insertItemList fall to downgrade logic", "homepage_hot", "ad_rerank"),
    custom = custom@{ method, _ ->
        if (method.parameterTypes.size != 1) return@custom false

        val payloadType = method.parameterTypes.single().toString()
        val instructions = method.implementation?.instructions ?: return@custom false
        val readsPayloadList = instructions.any { instruction ->
            instruction.getReference<FieldReference>()?.let { reference ->
                instruction.opcode == Opcode.IGET_OBJECT &&
                    reference.definingClass == payloadType &&
                    reference.type == "Ljava/util/List;"
            } == true
        }
        val readsPayloadSource = instructions.any { instruction ->
            instruction.getReference<FieldReference>()?.let { reference ->
                instruction.opcode == Opcode.IGET_OBJECT &&
                    reference.definingClass == payloadType &&
                    reference.type == "Ljava/lang/String;"
            } == true
        }
        val checksNativeAdState = instructions.any { instruction ->
            instruction.getReference<MethodReference>()?.let { reference ->
                reference.definingClass == AWEME_DESCRIPTOR &&
                    reference.name == "isAd" &&
                    reference.parameterTypes.isEmpty() &&
                    reference.returnType == "Z"
            } == true
        }

        readsPayloadList && readsPayloadSource && checksNativeAdState
    },
)

internal fun Method.countColdStartFeedItemListStores(): Int =
    implementation?.instructions?.count {
        it.opcode == Opcode.SPUT_OBJECT &&
            it.getReference<FieldReference>()?.type ==
            "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;"
    } ?: 0

internal fun Method.holdsColdStartStores(): Boolean =
    countColdStartFeedItemListStores().let { it in 1..4 || it == COLD_START_STORES }

internal fun coldStartInlined(golden: Method, offline: Method): Boolean =
    golden.coldStartCall() == offline.coldStartCall()

internal fun MethodReference.coldStartCall(): String =
    "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

internal fun coldStartHelperCalls(orchestrator: Method, golden: Method, offline: Method): List<MethodReference> {
    val cacheMethods = setOf(golden.coldStartCall(), offline.coldStartCall())
    return orchestrator.implementation?.instructions?.toList().orEmpty()
        .filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
        .mapNotNull { it.getReference<MethodReference>() }
        .filter { it.returnType == "Z" && it.coldStartCall() !in cacheMethods }
        .distinctBy { it.coldStartCall() }
}

internal fun <M : Method> coldStartOrchestrators(golden: Method, offline: Method, calls: Map<M, Set<String>>): List<M> {
    val wanted = setOf(golden.coldStartCall(), offline.coldStartCall())
    return calls.filter { (method, targets) ->
        targets.containsAll(wanted) && method.coldStartCall() !in wanted
    }.keys.toList()
}

internal object ColdStartGoldenCacheFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = emptyList(),
    strings = listOf("processGoldenVideoHitCache hitCache , time cost "),
    custom = { method, _ -> method.holdsColdStartStores() },
)

internal object ColdStartOfflineCacheFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = emptyList(),
    strings = listOf("processOfflineVideoHitCache error"),
    custom = { method, _ -> method.holdsColdStartStores() },
)

internal object CacheResultClassFingerprint : Fingerprint(
    name = "toString",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    strings = listOf("CacheLoadResult(success="),
)

internal object CacheResultNormalizerFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf("L"),
    filters = listOf(
        methodCall(
            definingClass = AWEME_DESCRIPTOR,
            name = "clearSurveyInfoForCacheConsume",
            parameters = emptyList(),
            returnType = "V",
        ),
    ),
    custom = custom@{ method, _ ->
        if (method.parameterTypes.size != 1) return@custom false

        method.implementation?.instructions?.count { instruction ->
            instruction.getReference<MethodReference>()?.let { reference ->
                reference.definingClass == AWEME_DESCRIPTOR &&
                    reference.name == "clearSurveyInfoForCacheConsume" &&
                    reference.parameterTypes.isEmpty() &&
                    reference.returnType == "V"
            } == true
        } == 2
    },
)

internal object CacheChainDeliveryFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("L"),
    custom = custom@{ method, classDef ->
        if (method.parameterTypes.size != 1 || classDef.fields.count() != 2) return@custom false

        val resultType = method.parameterTypes.single().toString()
        val instructions = method.implementation?.instructions ?: return@custom false
        val fieldReferences = instructions.mapNotNull { it.getReference<FieldReference>() }
        val methodReferences = instructions.mapNotNull { it.getReference<MethodReference>() }
        val ownFieldTypes = classDef.fields.map { it.type }.toSet()

        val readsResultPayload = fieldReferences.any { reference ->
            reference.definingClass == resultType &&
                reference.type.startsWith("L") &&
                reference.type != "Ljava/lang/String;"
        }
        val followsLinkedCacheSource = fieldReferences.any { reference ->
            reference.definingClass in ownFieldTypes && reference.type == reference.definingClass
        }
        val dispatchesNextCacheSource = methodReferences.any { reference ->
            reference.returnType == "V" &&
                reference.parameterTypes.size == 2 &&
                reference.parameterTypes.all { it.toString() in ownFieldTypes }
        }
        val launchesCoroutine = methodReferences.any { reference ->
            reference.parameterTypes.any { it.toString() == "Lkotlin/jvm/functions/Function2;" }
        }

        readsResultPayload && followsLinkedCacheSource &&
            dispatchesNextCacheSource && launchesCoroutine
    },
)

internal object InsertCacheWhenPlayLagFingerprint : Fingerprint(
    definingClass = INSERT_CACHE_WHEN_PLAY_LAG_COMPONENT_DESCRIPTOR,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf(AWEME_DESCRIPTOR, "I", "Z"),
    strings = listOf("middle_insert_when_video_lagging"),
    custom = { method, _ ->
        val references = method.implementation?.instructions
            ?.mapNotNull { it.getReference<MethodReference>() }
            ?: emptyList()

        references.any { reference ->
            reference.definingClass.endsWith("/AwemeBizOptExtKt;") &&
                reference.name == "setAwemeCacheType" &&
                reference.parameterTypes == listOf(AWEME_DESCRIPTOR, "I")
        } && references.any { reference ->
            reference.definingClass.endsWith("/DataLayerAbility;") &&
                reference.parameterTypes.firstOrNull()?.toString() == AWEME_DESCRIPTOR
        }
    },
)

internal object ReachBottomCacheDeliveryFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    strings = listOf("golden_house", "offline_video_useout", "golden_insert"),
    custom = custom@{ method, classDef ->
        if (method.parameterTypes.size != 1) return@custom false
        if (classDef.fields.none { it.type == REACH_BOTTOM_CACHE_COMPONENT_DESCRIPTOR }) {
            return@custom false
        }

        val references = method.implementation?.instructions
            ?.mapNotNull { it.getReference<MethodReference>() }
            ?: return@custom false
        references.any { reference ->
            reference.definingClass.endsWith("/DataLayerAbility;") &&
                reference.parameterTypes.firstOrNull()?.toString() == AWEME_DESCRIPTOR
        } && references.any { reference ->
            reference.definingClass.endsWith("/IFeedPanelPlatformAbility;") &&
                reference.parameterTypes == listOf("I", "Ljava/lang/String;", "Ljava/util/List;")
        }
    },
)

internal object ProfileRefreshResultFingerprint : Fingerprint(
    definingClass = PROFILE_AWEME_LIST_FRAGMENT_DESCRIPTOR,
    returnType = "V",
    parameters = listOf("Ljava/util/List;", "Z"),
    strings = listOf("onRefreshResult: type="),
)

internal object ProfileLoadMoreResultFingerprint : Fingerprint(
    definingClass = PROFILE_AWEME_LIST_FRAGMENT_DESCRIPTOR,
    returnType = "V",
    parameters = listOf("Ljava/util/List;", "Z"),
    strings = listOf("onLoadMoreResult: type="),
)

internal object ProfileLoadLatestResultFingerprint : Fingerprint(
    definingClass = PROFILE_AWEME_LIST_FRAGMENT_DESCRIPTOR,
    returnType = "V",
    parameters = listOf("Ljava/util/List;", "Z"),
    strings = listOf("onLoadLatestResult: type="),
)

internal object ProfileDetailAdEventFingerprint : Fingerprint(
    definingClass = DETAIL_FRAGMENT_DESCRIPTOR,
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "V",
    custom = custom@{ method, _ ->
        if (method.parameterTypes.size != 1) return@custom false

        val eventType = method.parameterTypes.single().toString()
        val instructions = method.implementation?.instructions ?: return@custom false
        val readsListFromEvent = instructions.any { instruction ->
            instruction.getReference<FieldReference>()?.let { reference ->
                instruction.opcode == Opcode.IGET_OBJECT &&
                    reference.definingClass == eventType &&
                    reference.type == "Ljava/util/List;"
            } == true
        }
        val forwardsListToDetailPager = instructions.any { instruction ->
            instruction.getReference<MethodReference>()?.let { reference ->
                reference.definingClass == DETAIL_PAGE_ABILITY_DESCRIPTOR &&
                    reference.parameterTypes == listOf("Ljava/util/List;") &&
                    reference.returnType == "V"
            } == true
        }

        readsListFromEvent && forwardsListToDetailPager
    },
)

internal object MidAdReplaceFingerprint : Fingerprint(
    definingClass = MID_AD_COMPONENT_DESCRIPTOR,
    returnType = "V",
    strings = listOf("midroll_ads_show"),
    custom = { method, _ ->
        AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.size == 5 &&
            method.parameterTypes[0].toString() == AWEME_DESCRIPTOR &&
            method.parameterTypes[1].toString() == AWEME_DESCRIPTOR &&
            method.parameterTypes[2].toString() == "Z"
    },
)

internal object MidAdComponentCreateFingerprint : Fingerprint(
    definingClass = MID_AD_COMPONENT_DESCRIPTOR,
    name = "onCreate",
    returnType = "V",
    parameters = listOf(),
)

internal object ProfileAdEligibilityFingerprint : Fingerprint(
    returnType = "Z",
    parameters = listOf(USER_DESCRIPTOR),
    strings = listOf("profile_ad_experiment"),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

internal object ProfileAdResponseReadFingerprint : Fingerprint(
    filters = listOf(
        fieldAccess(
            definingClass = PROFILE_AD_RESPONSE_DESCRIPTOR,
            name = "awemeList",
            type = "Ljava/util/List;",
        ),
    ),
)

internal object SearchResultRequestIdFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/search/pages/result/topsearch/core/model/SearchMixFeedList;",
    name = "setRequestId",
    returnType = "V",
    parameters = listOf("Ljava/lang/String;"),
)

internal object SearchLynxCardBindFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/search/lynx/core/ui/component/SearchLynxCardCell;",
    name = "onBindItemView",
    returnType = "V",
)

internal object SearchLynxHolderBindFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(
        "L",
        DYNAMIC_PATCH_DESCRIPTOR,
        "L",
        "L",
        LYNX_SSR_INFO_DESCRIPTOR,
        "L",
        "Z",
        "Z",
        SEARCH_MIX_FEED_DESCRIPTOR,
        "I",
        "Z",
    ),
    filters = listOf(
        methodCall(
            definingClass = DYNAMIC_PATCH_DESCRIPTOR,
        ),
    ),
)

internal object SearchDynamicHolderBindFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/search/lynx/core/ui/viewholder/DynamicViewHolder;",
    returnType = "V",
    custom = { method, _ ->
        val parameters = method.parameterTypes.map { it.toString() }
        parameters.size == 8 &&
            parameters[1] == DYNAMIC_PATCH_DESCRIPTOR &&
            parameters[4] == LYNX_SSR_INFO_DESCRIPTOR
    },
)

internal object FriendsFeedResponseFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/friendstab/api/FriendsFeedResponse;",
    name = "<init>",
    returnType = "V",
    parameters = listOf(
        "I", "Z", "Ljava/util/List;", "Ljava/lang/String;", "Ljava/lang/String;",
        "Lcom/ss/android/ugc/aweme/feed/model/LogPbBean;", "I", "Ljava/util/List;",
        "Ljava/util/List;", "Ljava/lang/String;",
    ),
)

internal object FriendsFeedAwemeListFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/friendstab/api/FriendsFeedResponse;",
    name = "getAwemeList",
    returnType = "Ljava/util/List;",
    parameters = emptyList(),
)

internal object FriendsFeedSuccessFingerprint : Fingerprint(
    name = "onSuccess",
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        fieldAccess(
            definingClass = "Lcom/ss/android/ugc/aweme/friendstab/api/FriendsFeedResponse;",
            name = "friendFeedData",
        ),
    ),
    custom = { method, _ ->
        method.implementation?.instructions?.any { instruction ->
            instruction.getReference<FieldReference>()?.let { reference ->
                reference.definingClass ==
                    "Lcom/ss/android/ugc/aweme/friendstab/api/FriendsFeedResponse;" &&
                    reference.name == "friendFeedData"
            } == true
        } == true
    },
)

internal object RepostFeedDataFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/repostfeed/model/RepostFeedResponse;",
    name = "getRepostFeedData",
    returnType = "Ljava/util/List;",
    parameters = emptyList(),
)

internal object DramaBlockingAdFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/impl/DramaBlockingAdServiceImpl;",
    returnType = "Z",
    parameters = listOf(AWEME_DESCRIPTOR),
)

internal object SeriesRealtimeAdValidFingerprint : Fingerprint(
    definingClass = "/innerfeed/realtimead/ShortDramaRealtimeAdRequester;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = listOf(AWEME_DESCRIPTOR),
)

internal object SeriesFeedRespConstructorFingerprint : Fingerprint(
    definingClass = SERIES_FEED_RESP_CLASS_DESCRIPTOR,
    name = "<init>",
    returnType = "V",
    filters = listOf(
        fieldAccess(
            opcode = Opcode.IPUT_OBJECT,
            definingClass = SERIES_FEED_RESP_CLASS_DESCRIPTOR,
            name = "feedItemList",
            type = "Ljava/util/List;",
        ),
    ),
)

internal object Lemon8CardRequestFingerprint : Fingerprint(
    returnType = "Ljava/util/List;",
    parameters = listOf(
        "L",
        "Lcom/ss/android/ugc/feed/platform/cardinsert/data/FeedCardInsertData;",
        "Ljava/util/List;",
    ),
    strings = listOf("fyp_big_card_not_interested_time"),
)
