package app.morphe.patches.tiktok.feedfilter

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.patches.tiktok.shared.callThroughLocals
import app.morphe.patches.tiktok.shared.declaredVersions
import app.morphe.patches.tiktok.shared.guardAtEntry
import app.morphe.patches.tiktok.shared.objectIn
import app.morphe.patches.tiktok.shared.requireLocals
import app.morphe.util.addInstruction
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.classesCallingMethods
import app.morphe.util.findInstructionIndicesReversedOrThrow
import app.morphe.util.findMutableMethodOf
import app.morphe.util.getFreeRegisterProvider
import app.morphe.util.getReference
import app.morphe.util.implementationOrPatchException
import app.morphe.util.numberOfParameterRegisters
import app.morphe.util.readOnly
import app.morphe.util.removeFlags
import app.morphe.util.singleOrPatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val FEED_ITEMS_FILTER_DESCRIPTOR =
    "Lapp/morphe/extension/tiktok/feedfilter/FeedItemsFilter;"
private const val CARD_FILTERS_CLASS_DESCRIPTOR =
    "Lapp/morphe/extension/tiktok/feedfilter/CardFilters;"
private const val SEARCH_LYNX_CARDS_CLASS_DESCRIPTOR =
    "Lapp/morphe/extension/tiktok/feedfilter/SearchLynxCards;"
private const val FEED_ITEM_LIST_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;"
private const val FOLLOW_FEED_LIST_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/follow/presenter/FollowFeedList;"
private const val PROFILE_DETAIL_PANEL_DESCRIPTOR =
    "Lcom/ss/android/ugc/aweme/detail/panel/ProfileDetailFragmentPanel;"

@Suppress("unused")
val removeFeedAdsPatch = bytecodePatch(
    name = "Remove feed ads",
    description = "Takes sponsored videos (\"Được tài trợ\") out of For You, Following, Friends, " +
        "Search, Profile pagers, Drama, TopView preload, mid-roll splices, and cached feeds, " +
        "along with creator commission posts, paid partnerships, branded content, and sponsored " +
        "LIVEs. Defaults to on in simpleApp settings > Feed filter.",
    default = true,
) {
    category("Feed filter")
    dependsOn(settingsPatch, sharedExtensionPatch)

    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        SettingsStatusLoadFingerprint.method.addInstruction(
            0,
            "invoke-static {}, " +
                "Lapp/morphe/extension/tiktok/settings/SettingsStatus;->enableRemoveFeedAds()V",
        )

        MainFeedResponseFingerprint.method.let { method ->
            val returnIndices = method.implementationOrPatchException("Remove feed ads").instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_OBJECT }
                .map { it.index }
                .toList()

            returnIndices.asReversed().forEach { returnIndex ->
                val register = (method.getInstruction(returnIndex) as OneRegisterInstruction).registerA
                method.addInstructionsAtControlFlowLabel(
                    returnIndex,
                    "invoke-static/range { v$register .. v$register }, " +
                        "$FEED_ITEMS_FILTER_DESCRIPTOR->filterAds($FEED_ITEM_LIST_DESCRIPTOR)V",
                )
            }
        }

        // Cold-start TopView preload ads leave the response before fetchFeedList returns.
        FeedApiFetchFingerprint.method.apply {
            addInstruction(0, "invoke-static {}, $FEED_ITEMS_FILTER_DESCRIPTOR->topViewPreloadInstalled()V")
            val (readIndex, read) = implementationOrPatchException("Remove feed ads").instructions.withIndex()
                .filter { it.value.isTopViewPreloadRead() }
                .singleOrPatchException("Remove feed ads: the feed fetch's one read of preloadAds")
            val listRegister = (read as TwoRegisterInstruction).registerA
            val holderRegister = read.registerB
            if (listRegister > 15 || holderRegister > 15) {
                throw PatchException(
                    "Remove feed ads: preloadAds is read into v$listRegister from v$holderRegister, " +
                        "past what the write-back can name.",
                )
            }
            addInstructions(
                readIndex + 1,
                """
                    invoke-static/range {v$listRegister .. v$listRegister}, $FEED_ITEMS_FILTER_DESCRIPTOR->dropTopViewPreload(Ljava/util/List;)Ljava/util/List;
                    move-result-object v$listRegister
                    iput-object v$listRegister, v$holderRegister, $FEED_ITEM_LIST_DESCRIPTOR->preloadAds:Ljava/util/List;
                """,
            )
        }

        // Last shared boundary before TikTok consumes a home-feed response (catches late hydration
        // and cache restores). Fails open so a filter failure never breaks the getter.
        FeedItemListGetItemsFingerprint.method.addInstruction(
            0,
            "invoke-static/range { p0 .. p0 }, " +
                "$FEED_ITEMS_FILTER_DESCRIPTOR->filterAdsOnRead($FEED_ITEM_LIST_DESCRIPTOR)V",
        )

        // Mark profile and opened-grid lists before dataUserId is stamped so profile/opened
        // routes keep their dedicated ad handling without losing organic posts.
        ProfileApiExecuteFingerprint.method.let { method ->
            val returnIndices = method.implementationOrPatchException("Remove feed ads").instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_OBJECT }
                .map { it.index }
                .toList()
            if (returnIndices.isEmpty()) {
                throw PatchException("Remove feed ads: apiExecuteGetJSONObject returns nothing to mark")
            }
            returnIndices.asReversed().forEach { returnIndex ->
                val register = (method.getInstruction(returnIndex) as OneRegisterInstruction).registerA
                method.addInstructionsAtControlFlowLabel(
                    returnIndex,
                    "invoke-static/range {v$register .. v$register}, " +
                        "$FEED_ITEMS_FILTER_DESCRIPTOR->markProfileResponse(Ljava/lang/Object;)V",
                )
            }
        }

        OpenedListFillFingerprint.method.let { method ->
            val instructions = method.implementationOrPatchException("Remove feed ads").instructions.toList()
            val copyIndex = instructions.indexOfFirst { it.isModelSetItems() }
            val readIndex = instructions.withIndex()
                .firstOrNull { it.index > copyIndex && it.value.isModelDataRead() }?.index
                ?: throw PatchException("Remove feed ads: the opened list's copy is never read back")
            val register = (instructions[readIndex] as OneRegisterInstruction).registerA
            method.addInstruction(
                readIndex + 1,
                "invoke-static/range {v$register .. v$register}, " +
                    "$FEED_ITEMS_FILTER_DESCRIPTOR->markOpenedList(Ljava/lang/Object;)V",
            )
        }

        // Following feed (uses FollowFeedList, never FeedItemList.getItems).
        FollowFeedFingerprint.method.filterFollowFeedAdsReturns()
        FollowFeedListGetItemsFingerprint.method.let { method ->
            val returnIndices = method.implementationOrPatchException("Remove feed ads").instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_OBJECT }
                .map { it.index }
            returnIndices.asReversed().forEach { returnIndex ->
                method.addInstructionsAtControlFlowLabel(
                    returnIndex,
                    "invoke-static/range {p0 .. p0}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterFollowAdsLate($FOLLOW_FEED_LIST_DESCRIPTOR)V",
                )
            }
        }
        FollowFeedPresenterPostProcessFingerprint.method.let { method ->
            val returnIndices = method.implementationOrPatchException("Remove feed ads").instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_VOID }
                .map { it.index }
            returnIndices.asReversed().forEach { returnIndex ->
                method.addInstructionsAtControlFlowLabel(
                    returnIndex,
                    "invoke-static/range {p1 .. p1}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterFollowAdsLate($FOLLOW_FEED_LIST_DESCRIPTOR)V",
                )
            }
        }

        // Profile grid & profile detail pager ads.
        listOf(
            ProfileRefreshResultFingerprint.method,
            ProfileLoadMoreResultFingerprint.method,
            ProfileLoadLatestResultFingerprint.method,
        ).forEach(MutableMethod::filterProfileAdsAfterNativeTransform)
        ProfileDetailAdEventFingerprint.method.filterProfileDetailAdEvent()

        val profileDetailDeliveries = mutableClassDefBy(PROFILE_DETAIL_PANEL_DESCRIPTOR).methods
            .filter { candidate ->
                candidate.returnType == "V" &&
                    candidate.parameterTypes.map(CharSequence::toString) ==
                    listOf("Ljava/util/List;", "Z")
            }
        if (profileDetailDeliveries.size != 2) {
            throw PatchException(
                "Expected two list deliveries on the profile detail panel, " +
                    "found ${profileDetailDeliveries.size}",
            )
        }
        profileDetailDeliveries.forEach { delivery ->
            delivery.addInstructions(
                0,
                """
                    invoke-static/range {p1 .. p1}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterProfileAdsOnly(Ljava/util/List;)Ljava/util/List;
                    move-result-object p1
                """,
            )
        }

        ProfileAdEligibilityFingerprint.method.apply {
            findInstructionIndicesReversedOrThrow { opcode == Opcode.RETURN }.forEach { index ->
                val register = getInstruction<OneRegisterInstruction>(index).registerA
                addInstructionsAtControlFlowLabel(
                    index,
                    """
                        invoke-static/range {v$register .. v$register}, $FEED_ITEMS_FILTER_DESCRIPTOR->allowProfileAdRequest(Z)Z
                        move-result v$register
                    """,
                )
            }
        }
        filterProfileAdResponseReads()

        // Mid-roll ad splice directly into the pager adapter.
        MidAdReplaceFingerprint.method.guardAtEntry(
            "Remove feed ads",
            "invoke-static {p1}, $FEED_ITEMS_FILTER_DESCRIPTOR->dropMidAd(Lcom/ss/android/ugc/aweme/feed/model/Aweme;)Z",
            "return-void",
        )
        MidAdComponentCreateFingerprint.method.addInstructions(
            0,
            "invoke-static {}, $FEED_ITEMS_FILTER_DESCRIPTOR->midAdInstalled()V",
        )

        // Search ads ("Được tài trợ" / "Sponsored" cards and hotel deals Lynx cards).
        val declaredBuild = packageMetadata.versionName in declaredVersions()
        SearchResultRequestIdFingerprint.method.addInstructions(
            0,
            "invoke-static/range {p0 .. p0}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterSearchAdsOnly(Ljava/lang/Object;)V",
        )
        fun lynxBind(fingerprint: Fingerprint) = if (declaredBuild) fingerprint.method else fingerprint.methodOrNull
        val holderBound =
            "invoke-static/range {p0 .. p2}, $SEARCH_LYNX_CARDS_CLASS_DESCRIPTOR->onHolderBound(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
        lynxBind(SearchLynxHolderBindFingerprint)?.addInstructions(0, holderBound)
        lynxBind(SearchDynamicHolderBindFingerprint)?.addInstructions(0, holderBound)
        lynxBind(SearchLynxCardBindFingerprint)?.addInstructions(
            0,
            "invoke-static/range {p0 .. p1}, $SEARCH_LYNX_CARDS_CLASS_DESCRIPTOR->onCardBound(Ljava/lang/Object;Ljava/lang/Object;)V",
        )

        // Friends tab & Reposts feed.
        FriendsFeedAwemeListFingerprint.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterFriendsAds(Ljava/lang/Object;)V",
        )
        FriendsFeedSuccessFingerprint.method.addInstruction(
            0,
            "invoke-static/range {p1 .. p1}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterFriendsAds(Ljava/lang/Object;)V",
        )
        FriendsFeedResponseFingerprint.method.apply {
            val returns = implementationOrPatchException("Remove feed ads").instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_VOID }
                .map { it.index }
                .toList()
            check(returns.isNotEmpty()) {
                "Remove feed ads: FriendsFeedResponse constructor does not return."
            }
            returns.asReversed().forEach { index ->
                addInstructionsAtControlFlowLabel(
                    index,
                    "invoke-static/range {p0 .. p0}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterFriendsAds(Ljava/lang/Object;)V",
                )
            }
        }
        val repostFeedData = if (declaredBuild) RepostFeedDataFingerprint.method else RepostFeedDataFingerprint.methodOrNull
        repostFeedData?.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterRepostAds(Ljava/lang/Object;)V",
        )

        // Late feed insertions (golden_house, middle_insert_when_video_lagging, ad_rerank).
        val finalFeedInsertionMethod = FinalFeedInsertionFingerprint.method
        val insertionPayloadType = finalFeedInsertionMethod.parameterTypes.single().toString()
        val insertionPayloadConstructors = mutableClassDefBy(insertionPayloadType).methods
            .filter(Method::isInsertionPayloadConstructor)
        if (insertionPayloadConstructors.size != 1) {
            throw PatchException(
                "Expected one final feed insertion payload constructor for $insertionPayloadType, " +
                    "found ${insertionPayloadConstructors.size}",
            )
        }
        insertionPayloadConstructors.single().filterLateInsertedAds(insertionPayloadType)
        InsertedFeedItemsFingerprint.method.addInstructions(
            0,
            """
                invoke-static/range {p0 .. p3}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterInsertedFeedAds(Lcom/ss/android/ugc/aweme/feed/panel/BaseListFragmentPanel;ILjava/lang/String;Ljava/util/List;)Ljava/util/List;
                move-result-object p3
            """,
        )

        // Cached single-item and cold-start feed deliveries.
        val cacheResultType = CacheResultClassFingerprint.originalClassDef.type
        val cacheResultClass = classDefBy(cacheResultType)
        val cachePayloads = cacheResultClass.fields.mapNotNull { field ->
            if (!field.type.startsWith("L")) return@mapNotNull null
            val payloadClass = classDefByOrNull(field.type) ?: return@mapNotNull null
            val awemeFields = payloadClass.fields.filter { candidate ->
                candidate.type == "Lcom/ss/android/ugc/aweme/feed/model/Aweme;"
            }
            if (awemeFields.size == 1) field to awemeFields.single() else null
        }
        if (cachePayloads.size != 1) {
            throw PatchException(
                "Expected one cache-result field holding an Aweme in $cacheResultType, found ${cachePayloads.size}",
            )
        }
        val (cachePayloadField, cachedAwemeField) = cachePayloads.single()
        val cacheSuccessFields = cacheResultClass.fields.filter { it.type == "Z" }
        if (cacheSuccessFields.size != 1) {
            throw PatchException(
                "Expected one cache-result success field in $cacheResultType, found ${cacheSuccessFields.size}",
            )
        }
        val cacheSuccessField = cacheSuccessFields.single()

        val cacheNormalizer = CacheResultNormalizerFingerprint.methodOrNull
        val legacyCacheChain = if (cacheNormalizer == null) CacheChainDeliveryFingerprint.methodOrNull else null
        if (cacheNormalizer == null && legacyCacheChain == null) {
            throw PatchException(
                "Expected a cache delivery strategy, found legacy=${legacyCacheChain != null}, normalizer=${cacheNormalizer != null}",
            )
        }
        when {
            cacheNormalizer != null -> {
                if (cacheNormalizer.parameterTypes.single().toString() != cacheResultType) {
                    throw PatchException("Cache normalizer and CacheLoadResult toString use different result contracts")
                }
                mutableClassDefBy(cacheResultType).letOtherClassesWrite(cachePayloadField)
                cacheNormalizer.filterNormalizedCacheDelivery(cachePayloadField, cachedAwemeField)
            }
            legacyCacheChain != null -> {
                if (legacyCacheChain.parameterTypes.single().toString() != cacheResultType) {
                    throw PatchException("Legacy cache callback and CacheLoadResult toString use different result contracts")
                }
                legacyCacheChain.filterChainedCacheDelivery(cachePayloadField, cachedAwemeField)
            }
        }
        InsertCacheWhenPlayLagFingerprint.method.filterPlayLagCacheInsertion()
        ReachBottomCacheDeliveryFingerprint.method.let { method ->
            if (method.parameterTypes.single().toString() != cacheResultType) {
                throw PatchException("Reach-bottom and chained cache callbacks use different result contracts")
            }
            method.filterReachBottomCacheDelivery(cachePayloadField, cachedAwemeField, cacheSuccessField)
        }

        // Cold-start golden and offline caches.
        val golden = ColdStartGoldenCacheFingerprint.method
        val offline = ColdStartOfflineCacheFingerprint.method
        val inlined = coldStartInlined(golden, offline)
        val orchestrators = if (inlined) emptyList() else findColdStartOrchestrators(golden, offline)
        if (!inlined && orchestrators.size != 1) {
            throw PatchException(
                "${orchestrators.size} methods call the golden and the offline cold-start method " +
                    "where one orchestrator was expected",
            )
        }
        val outlinedStores = orchestrators.flatMap { coldStartHelperCalls(it, golden, offline) }.mapNotNull { call ->
            val owner = classDefByOrNull(call.definingClass) ?: return@mapNotNull null
            val helper = owner.methods.firstOrNull { it.coldStartCall() == call.coldStartCall() }
            if (helper == null || helper.countColdStartFeedItemListStores() == 0) return@mapNotNull null
            mutableClassDefBy(call.definingClass).findMutableMethodOf(call)
        }
        val coldStartMethods = (listOf(golden, offline) + orchestrators + outlinedStores).distinctBy { method ->
            "${method.definingClass}->${method.name}${method.parameterTypes}${method.returnType}"
        }
        coldStartMethods.forEach { method ->
            if (method.returnType != "Z") {
                throw PatchException(
                    "Cold-start cache method ${method.definingClass}->${method.name} returns ${method.returnType}",
                )
            }
        }
        val coldStartStores = coldStartMethods.map { method ->
            method to method.implementation!!.instructions.withIndex()
                .filter { (_, instruction) ->
                    instruction.opcode == Opcode.SPUT_OBJECT &&
                        instruction.getReference<FieldReference>()?.type == FEED_ITEM_LIST_DESCRIPTOR
                }
                .map { it.index }
                .toList()
        }
        val cacheStoreCount = coldStartStores.sumOf { (_, indices) -> indices.size }
        check(cacheStoreCount == COLD_START_STORES) {
            "Expected $COLD_START_STORES cold-start cached FeedItemList stores, found $cacheStoreCount"
        }
        val offlineMarkers = coldStartMethods.flatMap { method ->
            method.implementation!!.instructions.withIndex().mapNotNull { (index, instruction) ->
                instruction.getReference<FieldReference>()?.let { reference ->
                    if (instruction.opcode == Opcode.SGET_OBJECT &&
                        reference.name == "OFFLINE_MODE" &&
                        reference.type == reference.definingClass
                    ) {
                        method to index
                    } else {
                        null
                    }
                }
            }
        }
        if (offlineMarkers.size != 1) {
            throw PatchException(
                "Expected one OFFLINE_MODE marker across cold-start cache methods, found ${offlineMarkers.size}",
            )
        }
        val (offlineMethod, offlineMarker) = offlineMarkers.single()
        val offlineStoreIndices = coldStartStores.single { (method, _) -> method === offlineMethod }
            .second.filter { it > offlineMarker }
        if (offlineStoreIndices.size != 1) {
            throw PatchException(
                "Expected one offline FeedItemList store after OFFLINE_MODE, found ${offlineStoreIndices.size}",
            )
        }
        val offlineStoreIndex = offlineStoreIndices.single()
        coldStartStores.forEachIndexed { methodOrdinal, (method, cacheStoreIndices) ->
            cacheStoreIndices.asReversed().forEachIndexed { ordinal, storeIndex ->
                val listRegister =
                    (method.implementation!!.instructions[storeIndex] as OneRegisterInstruction).registerA
                val filterMethod = if (method === offlineMethod && storeIndex == offlineStoreIndex) {
                    "filterOfflineAdsFeedList"
                } else {
                    "filterCachedAdsFeedList"
                }
                method.addInstructionsWithLabels(
                    storeIndex,
                    """
                        invoke-static/range {v$listRegister .. v$listRegister}, $FEED_ITEMS_FILTER_DESCRIPTOR->$filterMethod($FEED_ITEM_LIST_DESCRIPTOR)$FEED_ITEM_LIST_DESCRIPTOR
                        move-result-object v$listRegister
                        if-nez v$listRegister, :morphe_keep_cold_cache_${methodOrdinal}_$ordinal
                        const/4 v$listRegister, 0x0
                        return v$listRegister
                    """,
                    ExternalLabel("morphe_keep_cold_cache_${methodOrdinal}_$ordinal", method.getInstruction(storeIndex)),
                )
            }
        }

        // Drama/Series ads & Lemon8 promo cards.
        Lemon8CardRequestFingerprint.methodOrNull?.let { method ->
            method.requireLocals("Remove feed ads", 1)
            method.guardAtEntry(
                "Remove feed ads",
                "invoke-static {}, $CARD_FILTERS_CLASS_DESCRIPTOR->shouldSkipLemon8PromoRequest()Z",
                """
                    new-instance v0, Ljava/util/ArrayList;
                    invoke-direct {v0}, Ljava/util/ArrayList;-><init>()V
                    return-object v0
                """,
            )
        }
        DramaBlockingAdFingerprint.method.apply {
            findInstructionIndicesReversedOrThrow { opcode == Opcode.RETURN }.forEach { dramaReturnIndex ->
                val dramaRegister = getInstruction<OneRegisterInstruction>(dramaReturnIndex).registerA
                addInstructionsAtControlFlowLabel(
                    dramaReturnIndex,
                    """
                        invoke-static/range {v$dramaRegister .. v$dramaRegister}, $CARD_FILTERS_CLASS_DESCRIPTOR->shouldBlockForDramaAd(Z)Z
                        move-result v$dramaRegister
                    """,
                )
            }
        }
        SeriesRealtimeAdValidFingerprint.method.guardAtEntry(
            "Remove feed ads",
            "invoke-static {}, $CARD_FILTERS_CLASS_DESCRIPTOR->shouldRefuseSeriesRealtimeAd()Z",
            """
                const/4 v0, 0x0
                return v0
            """,
        )
        SeriesFeedRespConstructorFingerprint.method.filterDramaFeedOnConstruct()
    }
}

private fun MutableMethod.filterFollowFeedAdsReturns() {
    val code = implementation
        ?: throw PatchException("Remove feed ads: $definingClass->$name has no implementation")
    val returns = code.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN_OBJECT }
        .map { it.index to (it.value as OneRegisterInstruction).registerA }
    if (returns.isEmpty()) {
        throw PatchException("Remove feed ads: $definingClass->$name never returns an object")
    }
    val filter = ImmutableMethodReference(
        FEED_ITEMS_FILTER_DESCRIPTOR,
        "filterFollowAds",
        listOf(FOLLOW_FEED_LIST_DESCRIPTOR),
        "V",
    )
    val blocks = returns.map { it.second }.distinct().associateWith { register ->
        val blockIndex = code.instructions.size
        code.addInstruction(BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, register, 1, filter))
        code.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, register))
        blockIndex
    }
    returns.forEach { (index, register) ->
        val block = code.newLabelForIndex(blocks.getValue(register))
        code.replaceInstruction(index, BuilderInstruction10t(Opcode.GOTO, block))
    }
}

private fun filterProfileAdResponseReads() {
    val matches = ProfileAdResponseReadFingerprint.matchAllOrNull()
        ?.filterNot { it.originalClassDef.type.startsWith("Lapp/morphe/extension/") }
        .orEmpty()
    if (matches.isEmpty()) {
        throw PatchException(
            "Remove feed ads: nothing reads awemeList of $PROFILE_AD_RESPONSE_DESCRIPTOR any more.",
        )
    }
    matches.forEach { match ->
        val reader = match.method
        reader.implementation!!.instructions.withIndex()
            .filter { it.value.readsProfileAdList() }
            .map { it.index }
            .asReversed()
            .forEach { index ->
                val register = reader.getInstruction<TwoRegisterInstruction>(index).registerA
                reader.addInstructions(
                    index + 1,
                    """
                        invoke-static/range {v$register .. v$register}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterProfileAdResponse(Ljava/util/List;)Ljava/util/List;
                        move-result-object v$register
                    """,
                )
            }
    }
}

private fun Instruction.readsProfileAdList(): Boolean =
    opcode == Opcode.IGET_OBJECT && getReference<FieldReference>()?.let { field ->
        field.definingClass == PROFILE_AD_RESPONSE_DESCRIPTOR &&
            field.name == "awemeList" &&
            field.type == "Ljava/util/List;"
    } == true

private fun MutableMethod.filterDramaFeedOnConstruct() {
    val code = implementationOrPatchException("Remove feed ads")
    if (parameterTypes.firstOrNull()?.toString() != "Ljava/util/List;") {
        throw PatchException("Remove feed ads: SeriesFeedResp.<init> no longer takes the feed list first")
    }
    if (code.registerCount - numberOfParameterRegisters + 1 > 15) {
        throw PatchException("Remove feed ads: SeriesFeedResp.<init> keeps its list parameter past v15")
    }
    val returnIndices = code.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN_VOID }
        .map { it.index }
        .toList()
    if (returnIndices.isEmpty()) {
        throw PatchException("Remove feed ads: SeriesFeedResp.<init> has no return to hook")
    }
    returnIndices.asReversed().forEach { returnIndex ->
        addInstructionsAtControlFlowLabel(
            returnIndex,
            """
                iget-object p1, p0, $SERIES_FEED_RESP_CLASS_DESCRIPTOR->feedItemList:Ljava/util/List;
                invoke-static/range {p1 .. p1}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterDramaFeed(Ljava/util/List;)Ljava/util/List;
                move-result-object p1
                iput-object p1, p0, $SERIES_FEED_RESP_CLASS_DESCRIPTOR->feedItemList:Ljava/util/List;
            """,
        )
    }
}

private fun MutableClass.letOtherClassesWrite(field: FieldReference) {
    fields.single { it.name == field.name && it.type == field.type }.removeFlags(AccessFlags.FINAL)
}

private fun MutableMethod.filterNormalizedCacheDelivery(
    cachePayloadField: FieldReference,
    cachedAwemeField: FieldReference,
) {
    requireLocals("Remove feed ads", 1)
    val registers = implementation?.registerCount
        ?: throw PatchException("Remove feed ads: cache normalizer has no implementation")
    if (registers > 16) {
        throw PatchException(
            "Remove feed ads: cache normalizer holds $registers registers, past four-bit field reach.",
        )
    }

    addInstructionsWithLabels(
        0,
        """
            iget-object v0, p0, $cachePayloadField
            if-eqz v0, :morphe_keep_normalized_cache_result
            iget-object v0, v0, $cachedAwemeField
            invoke-static/range {v0 .. v0}, $FEED_ITEMS_FILTER_DESCRIPTOR->shouldKeepAdOnlyNormalizedCache(Lcom/ss/android/ugc/aweme/feed/model/Aweme;)Z
            move-result v0
            if-nez v0, :morphe_keep_normalized_cache_result
            const/4 v0, 0x0
            iput-object v0, p0, $cachePayloadField
        """,
        ExternalLabel("morphe_keep_normalized_cache_result", getInstruction(0)),
    )
}

private fun MutableMethod.filterChainedCacheDelivery(
    cachePayloadField: FieldReference,
    cachedAwemeField: FieldReference,
) {
    val instructions = implementation?.instructions
        ?: throw PatchException("Remove feed ads: chained cache delivery has no implementation")
    val payloadReadIndices = instructions.withIndex()
        .filter { (_, instruction) ->
            instruction.opcode == Opcode.IGET_OBJECT &&
                instruction.getReference<FieldReference>() == cachePayloadField
        }
        .map { it.index }
        .toList()
    if (payloadReadIndices.size != 1) {
        throw PatchException("Expected one cache payload read in chained cache delivery, found ${payloadReadIndices.size}")
    }
    val payloadReadIndex = payloadReadIndices.single()
    val payloadRead = getInstruction<TwoRegisterInstruction>(payloadReadIndex)
    val payloadRegister = payloadRead.registerA
    val resultRegister = payloadRead.registerB
    val nextSourceIndex = payloadReadIndex + 2
    if (instructions.getOrNull(payloadReadIndex + 1)?.opcode != Opcode.IF_NEZ) {
        throw PatchException("Chained cache delivery no longer branches on its payload")
    }
    val scratchRegister = getFreeRegisterProvider(
        payloadReadIndex,
        1,
        listOf(payloadRegister, resultRegister),
    ).getFreeRegister4Bit()

    addInstructionsWithLabels(
        payloadReadIndex,
        """
            iget-object v$scratchRegister, v$resultRegister, $cachePayloadField
            if-eqz v$scratchRegister, :morphe_cache_chain_native
            iget-object v$scratchRegister, v$scratchRegister, $cachedAwemeField
            invoke-static/range {v$scratchRegister .. v$scratchRegister}, $FEED_ITEMS_FILTER_DESCRIPTOR->shouldKeepAdOnlyChainedCache(Lcom/ss/android/ugc/aweme/feed/model/Aweme;)Z
            move-result v$scratchRegister
            if-eqz v$scratchRegister, :morphe_cache_chain_next_source
        """,
        ExternalLabel("morphe_cache_chain_native", getInstruction(payloadReadIndex)),
        ExternalLabel("morphe_cache_chain_next_source", getInstruction(nextSourceIndex)),
    )
}

private fun MutableMethod.filterPlayLagCacheInsertion() {
    requireLocals("Remove feed ads", 1)
    addInstructionsWithLabels(
        0,
        """
            invoke-static/range {p1 .. p1}, $FEED_ITEMS_FILTER_DESCRIPTOR->shouldKeepAdOnlyPlayLagCache(Lcom/ss/android/ugc/aweme/feed/model/Aweme;)Z
            move-result v0
            if-nez v0, :morphe_keep_play_lag_cache_item
            return-void
        """,
        ExternalLabel("morphe_keep_play_lag_cache_item", getInstruction(0)),
    )
}

private fun MutableMethod.filterReachBottomCacheDelivery(
    cachePayloadField: FieldReference,
    cachedAwemeField: FieldReference,
    cacheSuccessField: FieldReference,
) {
    requireLocals("Remove feed ads", 2)
    addInstructions(
        0,
        """
            move-object/from16 v0, p1
            iget-object v0, v0, $cachePayloadField
            if-eqz v0, :morphe_keep_reach_bottom_cache_result
            iget-object v0, v0, $cachedAwemeField
            invoke-static/range {v0 .. v0}, $FEED_ITEMS_FILTER_DESCRIPTOR->shouldKeepAdOnlyReachBottomCache(Lcom/ss/android/ugc/aweme/feed/model/Aweme;)Z
            move-result v0
            if-nez v0, :morphe_keep_reach_bottom_cache_result
            const/4 v0, 0x0
            move-object/from16 v1, p1
            iput-boolean v0, v1, $cacheSuccessField
            :morphe_keep_reach_bottom_cache_result
            nop
        """,
    )
}

private val INSERTION_PAYLOAD_PARAMETERS =
    listOf("I", "Ljava/lang/String;", "Ljava/util/List;").sorted()

private fun Method.isInsertionPayloadConstructor() =
    name == "<init>" &&
        returnType == "V" &&
        parameterTypes.map(CharSequence::toString).sorted() == INSERTION_PAYLOAD_PARAMETERS

private fun MutableMethod.insertionPayloadKeyRegister(): String {
    val keyIndex = parameterTypes.indexOfFirst { it.toString() == "Ljava/lang/String;" }
    if (keyIndex < 0) {
        throw PatchException("Final feed insertion payload constructor takes no feed key: $parameterTypes")
    }
    var register = if (AccessFlags.STATIC.value and accessFlags != 0) 0 else 1
    parameterTypes.take(keyIndex).forEach { register += if (it == "J" || it == "D") 2 else 1 }
    return "p$register"
}

private fun MutableMethod.filterLateInsertedAds(payloadType: String) {
    val listStoreIndices = implementationOrPatchException("Remove feed ads").instructions.withIndex()
        .filter { (_, instruction) ->
            instruction.opcode == Opcode.IPUT_OBJECT &&
                instruction.getReference<FieldReference>()?.let { reference ->
                    reference.definingClass == payloadType &&
                        reference.type == "Ljava/util/List;"
                } == true
        }
        .map { it.index }
        .toList()
    if (listStoreIndices.size != 1) {
        throw PatchException("Expected one List field store in final feed insertion payload constructor, found ${listStoreIndices.size}")
    }
    val listStoreIndex = listStoreIndices.single()
    val listRegister = getInstruction<TwoRegisterInstruction>(listStoreIndex).registerA
    val call = callThroughLocals(
        "Remove feed ads",
        "invoke-static",
        "$FEED_ITEMS_FILTER_DESCRIPTOR->filterLateInsertedAds(Ljava/lang/String;Ljava/util/List;)Ljava/util/List;",
        false,
        objectIn(insertionPayloadKeyRegister()),
        objectIn("v$listRegister"),
    )
    addInstructions(
        listStoreIndex,
        """
            $call
            move-result-object v$listRegister
        """,
    )
}

private fun MutableMethod.filterProfileAdsAfterNativeTransform() {
    val instructions = implementation?.instructions
        ?: throw PatchException("Remove feed ads: profile video result method has no implementation")
    val transformIndices = instructions.withIndex()
        .filter { (index, instruction) ->
            instruction.getReference<MethodReference>()?.let { reference ->
                reference.definingClass == definingClass &&
                    reference.parameterTypes == listOf("Ljava/util/List;") &&
                    reference.returnType == "Ljava/util/List;" &&
                    instructions.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
            } == true
        }
        .map { it.index }
        .toList()
    if (transformIndices.size != 1) {
        throw PatchException(
            "Expected one native profile list transform in $definingClass->$name, found ${transformIndices.size}",
        )
    }
    val resultIndex = transformIndices.single() + 1
    val resultRegister = getInstruction<OneRegisterInstruction>(resultIndex).registerA
    addInstructions(
        resultIndex + 1,
        """
            invoke-static/range {v$resultRegister .. v$resultRegister}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterProfileAdsOnly(Ljava/util/List;)Ljava/util/List;
            move-result-object v$resultRegister
        """,
    )
}

private fun MutableMethod.filterProfileDetailAdEvent() {
    val pagerUpdateIndices = implementationOrPatchException("Remove feed ads").instructions.withIndex()
        .filter { (_, instruction) ->
            instruction.getReference<MethodReference>()?.let { reference ->
                reference.definingClass == "Lcom/ss/android/ugc/aweme/detail/platform/IDetailPageAbility;" &&
                    reference.parameterTypes == listOf("Ljava/util/List;") &&
                    reference.returnType == "V"
            } == true
        }
        .map { it.index }
        .toList()
    if (pagerUpdateIndices.size != 1) {
        throw PatchException(
            "Expected one profile detail pager list update in $definingClass->$name, found ${pagerUpdateIndices.size}",
        )
    }
    val pagerUpdateIndex = pagerUpdateIndices.single()
    val pagerUpdate = getInstruction<FiveRegisterInstruction>(pagerUpdateIndex)
    if (pagerUpdate.registerCount != 2) {
        throw PatchException(
            "Expected profile detail pager update to use receiver and list registers, found ${pagerUpdate.registerCount}",
        )
    }
    val listRegister = pagerUpdate.registerD
    addInstructionsAtControlFlowLabel(
        pagerUpdateIndex,
        """
            invoke-static/range {v$listRegister .. v$listRegister}, $FEED_ITEMS_FILTER_DESCRIPTOR->filterProfileDetailAds(Ljava/util/List;)Ljava/util/List;
            move-result-object v$listRegister
        """,
    )
}

private fun findColdStartOrchestrators(
    golden: Method,
    offline: Method,
): List<MutableMethod> {
    val targets = setOf(golden.coldStartCall(), offline.coldStartCall())
    val calls = mutableMapOf<MutableMethod, MutableSet<String>>()
    for (callerType in classesCallingMethods(targets)) {
        if (callerType.startsWith("Lapp/morphe/extension/")) continue
        val owner = classDefByOrNull(callerType) ?: continue
        owner.methods.map(Method::readOnly).forEach { method ->
            val matched = method.implementation?.instructions
                ?.filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
                ?.mapNotNull { it.getReference<MethodReference>()?.toString() }
                ?.filter { it in targets }
                .orEmpty()
            if (matched.isNotEmpty()) {
                val mutable = mutableClassDefBy(owner).findMutableMethodOf(method)
                calls.getOrPut(mutable) { mutableSetOf() }.addAll(matched)
            }
        }
    }
    return coldStartOrchestrators(golden, offline, calls)
}
