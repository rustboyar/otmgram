package dev.otmgram.data

import dev.otmgram.R
import dev.otmgram.core.Strings
import org.drinkless.tdlib.TdApi

/**
 * TDLib service events (is_service_message_content in MessageContentType.cpp).
 * Keep individual calls as bubbles so their direction, duration and actions stay available.
 */
val TdApi.Message.isService: Boolean
    get() = when (content) {
        is TdApi.MessageBasicGroupChatCreate,
        is TdApi.MessageBotWriteAccessAllowed,
        is TdApi.MessageChatAddMembers,
        is TdApi.MessageChatAddedToCommunity,
        is TdApi.MessageChatBoost,
        is TdApi.MessageChatChangePhoto,
        is TdApi.MessageChatChangeTitle,
        is TdApi.MessageChatDeleteMember,
        is TdApi.MessageChatDeletePhoto,
        is TdApi.MessageChatHasProtectedContentDisableRequested,
        is TdApi.MessageChatHasProtectedContentToggled,
        is TdApi.MessageChatJoinByLink,
        is TdApi.MessageChatJoinByRequest,
        is TdApi.MessageChatJoinFromCommunity,
        is TdApi.MessageChatOwnerChanged,
        is TdApi.MessageChatOwnerLeft,
        is TdApi.MessageChatRemovedFromCommunity,
        is TdApi.MessageChatSetBackground,
        is TdApi.MessageChatSetMessageAutoDeleteTime,
        is TdApi.MessageChatSetTheme,
        is TdApi.MessageChatShared,
        is TdApi.MessageChatUpgradeFrom,
        is TdApi.MessageChatUpgradeTo,
        is TdApi.MessageChecklistTasksAdded,
        is TdApi.MessageChecklistTasksDone,
        is TdApi.MessageContactRegistered,
        is TdApi.MessageCustomServiceAction,
        is TdApi.MessageDirectMessagePriceChanged,
        is TdApi.MessageForumTopicCreated,
        is TdApi.MessageForumTopicEdited,
        is TdApi.MessageForumTopicIsClosedToggled,
        is TdApi.MessageForumTopicIsHiddenToggled,
        is TdApi.MessageGameScore,
        is TdApi.MessageGift,
        is TdApi.MessageGiftedGrams,
        is TdApi.MessageGiftedPremium,
        is TdApi.MessageGiftedStars,
        is TdApi.MessageGiveawayCompleted,
        is TdApi.MessageGiveawayCreated,
        is TdApi.MessageGiveawayPrizeStars,
        is TdApi.MessageGroupCall,
        is TdApi.MessageInviteVideoChatParticipants,
        is TdApi.MessageManagedBotCreated,
        is TdApi.MessagePaidMessagePriceChanged,
        is TdApi.MessagePaidMessagesRefunded,
        is TdApi.MessagePassportDataReceived,
        is TdApi.MessagePassportDataSent,
        is TdApi.MessagePaymentRefunded,
        is TdApi.MessagePaymentSuccessful,
        is TdApi.MessagePaymentSuccessfulBot,
        is TdApi.MessagePinMessage,
        is TdApi.MessagePollOptionAdded,
        is TdApi.MessagePollOptionDeleted,
        is TdApi.MessagePremiumGiftCode,
        is TdApi.MessageProximityAlertTriggered,
        is TdApi.MessageRefundedUpgradedGift,
        is TdApi.MessageScreenshotTaken,
        is TdApi.MessageSuggestBirthdate,
        is TdApi.MessageSuggestProfilePhoto,
        is TdApi.MessageSuggestedPostApprovalFailed,
        is TdApi.MessageSuggestedPostApproved,
        is TdApi.MessageSuggestedPostDeclined,
        is TdApi.MessageSuggestedPostPaid,
        is TdApi.MessageSuggestedPostRefunded,
        is TdApi.MessageSupergroupChatCreate,
        is TdApi.MessageTonConnectRequest,
        is TdApi.MessageTonWalletTransfer,
        is TdApi.MessageUnpaidMessagesAllowedByLink,
        is TdApi.MessageUpgradedGift,
        is TdApi.MessageUpgradedGiftPurchaseOffer,
        is TdApi.MessageUpgradedGiftPurchaseOfferRejected,
        is TdApi.MessageUsersShared,
        is TdApi.MessageVideoChatEnded,
        is TdApi.MessageVideoChatScheduled,
        is TdApi.MessageVideoChatStarted,
        is TdApi.MessageWebAppDataReceived,
        is TdApi.MessageWebAppDataSent,
        -> true
        else -> false
    }

/** One-line description of a message: its text, or the kind of media with caption. */
fun TdApi.Message.summary(strings: Strings): String = content.summary(strings, isOutgoing)

fun TdApi.MessageContent.summary(strings: Strings, outgoing: Boolean? = null): String {
    fun kind(id: Int) = strings.get(id)
    fun withCaption(kind: String, caption: TdApi.FormattedText) =
        if (caption.text.isEmpty()) kind else strings.get(R.string.summary_with_caption, kind, caption.maskedText())
    return when (val content = this) {
        is TdApi.MessageText -> content.text.maskedText()
        is TdApi.MessageRichMessage -> content.message.formatted(strings)?.richPreview() ?: kind(R.string.summary_rich_message)
        is TdApi.MessageAnimatedEmoji -> content.emoji
        is TdApi.MessagePhoto -> withCaption(kind(R.string.summary_photo), content.caption)
        is TdApi.MessageVideo -> withCaption(kind(R.string.summary_video), content.caption)
        is TdApi.MessageVoiceNote -> withCaption(kind(R.string.summary_voice), content.caption)
        is TdApi.MessageVideoNote -> kind(R.string.summary_video_note)
        is TdApi.MessageSticker -> listOf(content.sticker.emoji, kind(R.string.summary_sticker)).filter { it.isNotEmpty() }.joinToString(" ")
        is TdApi.MessageAnimation -> withCaption(kind(R.string.summary_gif), content.caption)
        is TdApi.MessageDocument -> withCaption(content.document.fileName.ifEmpty { kind(R.string.summary_file) }, content.caption)
        is TdApi.MessageAudio -> withCaption(kind(R.string.summary_audio), content.caption)
        is TdApi.MessageLocation -> kind(R.string.summary_location)
        is TdApi.MessageLiveLocation -> kind(R.string.summary_live_location)
        is TdApi.MessageCall -> content.callSummary(strings, outgoing)
        is TdApi.MessageDice -> content.emoji + if (content.value > 0) " ${content.value}" else ""
        is TdApi.MessageStakeDice -> kind(R.string.summary_dice) + " ${content.value}"
        is TdApi.MessagePoll -> content.poll?.question?.maskedText()?.takeIf { it.isNotBlank() } ?: kind(R.string.kind_poll)
        is TdApi.MessageChecklist -> content.list.title.maskedText().ifBlank { kind(R.string.kind_checklist) }
        is TdApi.MessageGame -> content.game.title.ifBlank { kind(R.string.kind_game) }
        is TdApi.MessageVenue -> content.venue.title.ifBlank { kind(R.string.summary_venue) }
        is TdApi.MessagePaidMedia -> withCaption(kind(R.string.kind_paid_media), content.caption)
        is TdApi.MessageInvoice -> content.productInfo.title.ifBlank { kind(R.string.kind_invoice) }
        is TdApi.MessageCustomServiceAction -> content.text
        is TdApi.MessageContact -> listOf(contact.firstName, contact.lastName).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { kind(R.string.summary_contact) }
        is TdApi.MessageBasicGroupChatCreate, is TdApi.MessageSupergroupChatCreate -> kind(R.string.summary_group_created)
        is TdApi.MessageChatAddMembers, is TdApi.MessageChatJoinByLink -> kind(R.string.summary_joined_group)
        is TdApi.MessageChatDeleteMember -> kind(R.string.summary_left_group)
        is TdApi.MessageChatChangeTitle -> strings.get(R.string.summary_group_renamed, content.title)
        is TdApi.MessageChatChangePhoto -> kind(R.string.summary_group_photo)
        is TdApi.MessagePinMessage -> kind(R.string.summary_pinned)
        is TdApi.MessageContactRegistered -> kind(R.string.summary_joined_telegram)
        is TdApi.MessageBotWriteAccessAllowed -> kind(R.string.kind_bot_write_access_allowed)
        is TdApi.MessageChatAddedToCommunity -> kind(R.string.kind_chat_added_to_community)
        is TdApi.MessageChatBoost -> kind(R.string.kind_chat_boost)
        is TdApi.MessageChatDeletePhoto -> kind(R.string.kind_chat_delete_photo)
        is TdApi.MessageChatHasProtectedContentDisableRequested -> kind(R.string.kind_chat_has_protected_content_disable_requested)
        is TdApi.MessageChatHasProtectedContentToggled -> kind(R.string.kind_chat_has_protected_content_toggled)
        is TdApi.MessageChatJoinByRequest, is TdApi.MessageChatJoinFromCommunity -> kind(R.string.kind_chat_join_by_request)
        is TdApi.MessageChatOwnerChanged -> kind(R.string.kind_chat_owner_changed)
        is TdApi.MessageChatOwnerLeft -> kind(R.string.kind_chat_owner_left)
        is TdApi.MessageChatRemovedFromCommunity -> kind(R.string.kind_chat_removed_from_community)
        is TdApi.MessageChatSetBackground -> kind(R.string.kind_chat_set_background)
        is TdApi.MessageChatSetMessageAutoDeleteTime -> kind(R.string.kind_chat_set_message_auto_delete_time)
        is TdApi.MessageChatSetTheme -> kind(R.string.kind_chat_set_theme)
        is TdApi.MessageChatShared -> kind(R.string.kind_chat_shared)
        is TdApi.MessageChatUpgradeFrom, is TdApi.MessageChatUpgradeTo -> kind(R.string.kind_chat_upgrade_to)
        is TdApi.MessageChecklistTasksAdded -> kind(R.string.kind_checklist_tasks_added)
        is TdApi.MessageChecklistTasksDone -> kind(R.string.kind_checklist_tasks_done)
        is TdApi.MessageExpiredPhoto -> kind(R.string.kind_expired_photo)
        is TdApi.MessageExpiredVideo -> kind(R.string.kind_expired_video)
        is TdApi.MessageExpiredVideoNote -> kind(R.string.kind_expired_video_note)
        is TdApi.MessageExpiredVoiceNote -> kind(R.string.kind_expired_voice_note)
        is TdApi.MessageForumTopicCreated -> kind(R.string.kind_forum_topic_created)
        is TdApi.MessageForumTopicEdited -> kind(R.string.kind_forum_topic_edited)
        is TdApi.MessageForumTopicIsClosedToggled -> kind(R.string.kind_forum_topic_is_closed_toggled)
        is TdApi.MessageForumTopicIsHiddenToggled -> kind(R.string.kind_forum_topic_is_hidden_toggled)
        is TdApi.MessageGameScore -> kind(R.string.kind_game_score)
        is TdApi.MessageGift, is TdApi.MessageUpgradedGift -> kind(R.string.kind_gift)
        is TdApi.MessageGiftedGrams -> kind(R.string.kind_gifted_grams)
        is TdApi.MessageGiftedPremium, is TdApi.MessagePremiumGiftCode -> kind(R.string.kind_gifted_premium)
        is TdApi.MessageGiftedStars, is TdApi.MessageGiveawayPrizeStars -> kind(R.string.kind_gifted_stars)
        is TdApi.MessageGiveawayCompleted -> kind(R.string.kind_giveaway_completed)
        is TdApi.MessageGiveaway, is TdApi.MessageGiveawayCreated -> kind(R.string.kind_giveaway_created)
        is TdApi.MessageGiveawayWinners -> kind(R.string.kind_giveaway_winners)
        is TdApi.MessageGroupCall -> kind(R.string.kind_group_call)
        is TdApi.MessageInviteVideoChatParticipants -> kind(R.string.kind_invite_video_chat_participants)
        is TdApi.MessageManagedBotCreated -> kind(R.string.kind_managed_bot_created)
        is TdApi.MessageDirectMessagePriceChanged, is TdApi.MessagePaidMessagePriceChanged -> kind(R.string.kind_paid_message_price_changed)
        is TdApi.MessagePaidMessagesRefunded -> kind(R.string.kind_paid_messages_refunded)
        is TdApi.MessagePassportDataReceived, is TdApi.MessagePassportDataSent -> kind(R.string.kind_passport_data_sent)
        is TdApi.MessagePaymentRefunded -> kind(R.string.kind_payment_refunded)
        is TdApi.MessagePaymentSuccessful, is TdApi.MessagePaymentSuccessfulBot -> kind(R.string.kind_payment_successful)
        is TdApi.MessagePollOptionAdded -> kind(R.string.kind_poll_option_added)
        is TdApi.MessagePollOptionDeleted -> kind(R.string.kind_poll_option_deleted)
        is TdApi.MessageProximityAlertTriggered -> kind(R.string.kind_proximity_alert_triggered)
        is TdApi.MessageRefundedUpgradedGift -> kind(R.string.kind_refunded_upgraded_gift)
        is TdApi.MessageScreenshotTaken -> kind(R.string.kind_screenshot_taken)
        is TdApi.MessageStory -> kind(R.string.kind_story)
        is TdApi.MessageSuggestBirthdate -> kind(R.string.kind_suggest_birthdate)
        is TdApi.MessageSuggestProfilePhoto -> kind(R.string.kind_suggest_profile_photo)
        is TdApi.MessageSuggestedPostApprovalFailed -> kind(R.string.kind_suggested_post_approval_failed)
        is TdApi.MessageSuggestedPostApproved -> kind(R.string.kind_suggested_post_approved)
        is TdApi.MessageSuggestedPostDeclined -> kind(R.string.kind_suggested_post_declined)
        is TdApi.MessageSuggestedPostPaid -> kind(R.string.kind_suggested_post_paid)
        is TdApi.MessageSuggestedPostRefunded -> kind(R.string.kind_suggested_post_refunded)
        is TdApi.MessageTonConnectRequest -> kind(R.string.kind_ton_connect_request)
        is TdApi.MessageTonWalletTransfer -> kind(R.string.kind_ton_wallet_transfer)
        is TdApi.MessageUnpaidMessagesAllowedByLink -> kind(R.string.kind_unpaid_messages_allowed_by_link)
        is TdApi.MessageUnsupported -> kind(R.string.kind_unsupported)
        is TdApi.MessageUpgradedGiftPurchaseOffer -> kind(R.string.kind_upgraded_gift_purchase_offer)
        is TdApi.MessageUpgradedGiftPurchaseOfferRejected -> kind(R.string.kind_upgraded_gift_purchase_offer_rejected)
        is TdApi.MessageUsersShared -> kind(R.string.kind_users_shared)
        is TdApi.MessageVideoChatEnded -> kind(R.string.kind_video_chat_ended)
        is TdApi.MessageVideoChatScheduled -> kind(R.string.kind_video_chat_scheduled)
        is TdApi.MessageVideoChatStarted -> kind(R.string.kind_video_chat_started)
        is TdApi.MessageWebAppDataReceived, is TdApi.MessageWebAppDataSent -> kind(R.string.kind_web_app_data_sent)
        else -> kind(R.string.kind_unsupported)
    }
}

/** A reply may include the call content without the original message's direction. */
private fun TdApi.MessageCall.callSummary(strings: Strings, outgoing: Boolean?): String {
    val label = when (outgoing) {
        true -> if (isVideo) R.string.call_outgoing_video else R.string.call_outgoing_voice
        false -> if (isVideo) R.string.call_incoming_video else R.string.call_incoming_voice
        null -> if (isVideo) R.string.summary_video_call else R.string.summary_call
    }
    val detail = when {
        duration >= 3600 -> "%d:%02d:%02d".format(duration / 3600, duration / 60 % 60, duration % 60)
        duration > 0 -> "%d:%02d".format(duration / 60, duration % 60)
        discardReason is TdApi.CallDiscardReasonMissed -> strings.get(if (outgoing == true) R.string.call_missed else R.string.call_history_missed)
        discardReason is TdApi.CallDiscardReasonDeclined -> strings.get(R.string.call_history_declined)
        discardReason is TdApi.CallDiscardReasonDisconnected -> strings.get(R.string.call_history_failed)
        else -> return strings.get(label)
    }
    return strings.get(R.string.call_history_detail, strings.get(label), detail)
}

/**
 * An event as the chat shows it, saying who: "Anna added Lea and Tom", "You left the group".
 * [name] gives a user's or chat's name, null if not known (yet); then it's the [summary].
 */
fun TdApi.Message.eventNote(strings: Strings, name: (Long) -> String?): String {
    val actor = when {
        isOutgoing -> strings.get(R.string.event_you)
        else -> senderId.id()?.let(name)
    } ?: return summary(strings)
    fun names(ids: List<Long>): String? {
        val known = ids.map { name(it) ?: return null }
        return if (known.size < 2) known.firstOrNull() else strings.get(R.string.names_and, known.dropLast(1).joinToString(", "), known.last())
    }
    return when (val content = content) {
        is TdApi.MessageBasicGroupChatCreate, is TdApi.MessageSupergroupChatCreate -> strings.get(R.string.event_created, actor)
        is TdApi.MessageChatAddMembers -> {
            val added = content.memberUserIds.toList()
            if (added == listOfNotNull(senderId.id())) {
                strings.get(R.string.event_joined, actor)
            } else {
                names(added)?.let { strings.get(R.string.event_added, actor, it) } ?: summary(strings)
            }
        }
        is TdApi.MessageChatJoinByLink -> strings.get(R.string.event_joined_by_link, actor)
        is TdApi.MessageChatDeleteMember -> if (content.userId == senderId.id()) {
            strings.get(R.string.event_left, actor)
        } else {
            names(listOf(content.userId))?.let { strings.get(R.string.event_removed, actor, it) } ?: summary(strings)
        }
        is TdApi.MessageChatChangeTitle -> strings.get(R.string.event_renamed, actor, content.title)
        is TdApi.MessageChatChangePhoto -> strings.get(R.string.event_photo, actor)
        is TdApi.MessagePinMessage -> strings.get(R.string.event_pinned, actor)
        is TdApi.MessageContactRegistered -> strings.get(R.string.event_joined_telegram, actor)
        else -> summary(strings)
    }
}

/** The user or chat id of a sender. */
private fun TdApi.MessageSender.id(): Long? = when (this) {
    is TdApi.MessageSenderUser -> userId
    is TdApi.MessageSenderChat -> chatId
    else -> null
}

/** What a message from a push notification is, when TDLib knows only that much yet. */
fun TdApi.PushMessageContent.summary(strings: Strings): String {
    fun kind(id: Int) = strings.get(id)
    // Push-only payloads lack entities. Wait for the full message before showing text or captions.
    return when (val content = this) {
        is TdApi.PushMessageContentPoll -> kind(R.string.kind_poll)
        is TdApi.PushMessageContentChecklist -> kind(R.string.kind_checklist)
        is TdApi.PushMessageContentGame -> content.title.ifBlank { kind(R.string.kind_game) }
        is TdApi.PushMessageContentText -> kind(R.string.kind_hidden)
        is TdApi.PushMessageContentPhoto -> kind(R.string.summary_photo)
        is TdApi.PushMessageContentVideo -> kind(R.string.summary_video)
        is TdApi.PushMessageContentVoiceNote -> kind(R.string.summary_voice)
        is TdApi.PushMessageContentVideoNote -> kind(R.string.summary_video_note)
        is TdApi.PushMessageContentSticker -> listOf(content.emoji, kind(R.string.summary_sticker)).filter { it.isNotEmpty() }.joinToString(" ")
        is TdApi.PushMessageContentAnimation -> kind(R.string.summary_gif)
        is TdApi.PushMessageContentDocument -> content.document?.fileName?.takeIf { it.isNotEmpty() } ?: kind(R.string.summary_file)
        is TdApi.PushMessageContentAudio -> kind(R.string.summary_audio)
        is TdApi.PushMessageContentLocation -> kind(if (content.isLive) R.string.summary_live_location else R.string.summary_location)
        is TdApi.PushMessageContentBasicGroupChatCreate -> kind(R.string.kind_basic_group_chat_create)
        is TdApi.PushMessageContentChatChangePhoto -> kind(R.string.kind_chat_change_photo)
        is TdApi.PushMessageContentChatChangeTitle -> kind(R.string.kind_chat_change_title)
        is TdApi.PushMessageContentChatDeleteMember -> kind(R.string.kind_chat_delete_member)
        is TdApi.PushMessageContentChatAddMembers, is TdApi.PushMessageContentChatJoinByLink, is TdApi.PushMessageContentChatJoinByRequest -> kind(R.string.kind_chat_join_by_request)
        is TdApi.PushMessageContentChatSetBackground -> kind(R.string.kind_chat_set_background)
        is TdApi.PushMessageContentChatSetTheme -> kind(R.string.kind_chat_set_theme)
        is TdApi.PushMessageContentChecklistTasksAdded -> kind(R.string.kind_checklist_tasks_added)
        is TdApi.PushMessageContentChecklistTasksDone -> kind(R.string.kind_checklist_tasks_done)
        is TdApi.PushMessageContentContact -> kind(R.string.kind_contact)
        is TdApi.PushMessageContentContactRegistered -> kind(R.string.kind_contact_registered)
        is TdApi.PushMessageContentGameScore -> kind(R.string.kind_game_score)
        is TdApi.PushMessageContentGift, is TdApi.PushMessageContentUpgradedGift -> kind(R.string.kind_gift)
        is TdApi.PushMessageContentPremiumGiftCode -> kind(R.string.kind_gifted_premium)
        is TdApi.PushMessageContentGiveaway -> kind(R.string.kind_giveaway_created)
        is TdApi.PushMessageContentHidden -> kind(R.string.kind_hidden)
        is TdApi.PushMessageContentInviteVideoChatParticipants -> kind(R.string.kind_invite_video_chat_participants)
        is TdApi.PushMessageContentInvoice -> kind(R.string.kind_invoice)
        is TdApi.PushMessageContentMediaAlbum -> kind(R.string.kind_media_album)
        is TdApi.PushMessageContentMessageForwards -> kind(R.string.kind_message_forwards)
        is TdApi.PushMessageContentPaidMedia -> kind(R.string.kind_paid_media)
        is TdApi.PushMessageContentPollOptionAdded -> kind(R.string.kind_poll_option_added)
        is TdApi.PushMessageContentProximityAlertTriggered -> kind(R.string.kind_proximity_alert_triggered)
        is TdApi.PushMessageContentRecurringPayment -> kind(R.string.kind_recurring_payment)
        is TdApi.PushMessageContentScreenshotTaken -> kind(R.string.kind_screenshot_taken)
        is TdApi.PushMessageContentStory -> kind(R.string.kind_story)
        is TdApi.PushMessageContentSuggestBirthdate -> kind(R.string.kind_suggest_birthdate)
        is TdApi.PushMessageContentSuggestProfilePhoto -> kind(R.string.kind_suggest_profile_photo)
        is TdApi.PushMessageContentTonConnectRequest -> kind(R.string.kind_ton_connect_request)
        is TdApi.PushMessageContentTonWalletTransfer -> kind(R.string.kind_ton_wallet_transfer)
        is TdApi.PushMessageContentVideoChatEnded -> kind(R.string.kind_video_chat_ended)
        is TdApi.PushMessageContentVideoChatStarted -> kind(R.string.kind_video_chat_started)
        else -> kind(R.string.kind_unsupported)
    }
}
