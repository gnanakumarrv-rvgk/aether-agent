package com.aether.agent.agent

import com.aether.agent.ai.AgentActionDecision
import com.aether.agent.ai.AgentActionType

data class SafetyCheckResult(
    val requiresConfirmation: Boolean,
    val reason: String? = null
)

/**
 * Intercepts destructive or sensitive actions (payments, deleting files, uninstalling,
 * or messaging unknown contacts) and requires brief voice/visual confirmation.
 */
object SafetyGuardEngine {

    private val paymentTerms = listOf(
        "pay", "upi", "checkout", "purchase", "buy now", "transfer", "send money"
    )
    private val destructiveTerms = listOf(
        "delete", "uninstall", "remove", "erase", "format", "factory reset", "clear data"
    )
    private val messagingApps = listOf(
        "com.whatsapp", "com.google.android.apps.messaging", "org.telegram.messenger"
    )

    fun evaluate(
        decision: AgentActionDecision,
        currentPackage: String,
        screenTree: String
    ): SafetyCheckResult {
        if (decision.isSensitiveOrDestructive) {
            return SafetyCheckResult(
                requiresConfirmation = true,
                reason = decision.safetyReason ?: "Sensitive action: ${decision.humanSummary}"
            )
        }

        val combined = buildString {
            append(decision.humanSummary).append(' ')
            append(decision.targetText.orEmpty()).append(' ')
            append(decision.inputText.orEmpty()).append(' ')
            append(decision.thought)
        }.lowercase()

        if (paymentTerms.any { combined.contains(it) }) {
            return SafetyCheckResult(
                requiresConfirmation = true,
                reason = "Financial or payment action detected (${decision.humanSummary})"
            )
        }

        if (destructiveTerms.any { combined.contains(it) }) {
            return SafetyCheckResult(
                requiresConfirmation = true,
                reason = "Destructive action detected (${decision.humanSummary})"
            )
        }

        if (messagingApps.any { currentPackage.contains(it) } &&
            decision.action == AgentActionType.TAP_NODE_TEXT &&
            decision.targetText?.equals("Send", ignoreCase = true) == true
        ) {
            val unsavedContact = screenTree.contains("Add to contacts", ignoreCase = true) ||
                screenTree.contains("Not in your contacts", ignoreCase = true)
            if (unsavedContact) {
                return SafetyCheckResult(
                    requiresConfirmation = true,
                    reason = "Sending message to an unsaved contact"
                )
            }
        }

        return SafetyCheckResult(requiresConfirmation = false)
    }
}
