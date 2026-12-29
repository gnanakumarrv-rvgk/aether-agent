package com.aether.agent

import com.aether.agent.agent.SafetyGuardEngine
import com.aether.agent.ai.AgentActionDecision
import com.aether.agent.ai.AgentActionType
import com.aether.agent.ai.AgentPromptBuilder
import com.aether.agent.ai.AgentPromptContext
import com.aether.agent.ai.OnDeviceHeuristicPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGuardAndPlannerTest {

    @Test
    fun `safety guard blocks payment action without confirmation`() {
        val decision = AgentActionDecision(
            thought = "User asked to send money",
            action = AgentActionType.TAP_NODE_TEXT,
            targetText = "Pay Now",
            humanSummary = "Tapping UPI Pay Now"
        )
        val result = SafetyGuardEngine.evaluate(decision, "com.phonepe.app", "[]")
        assertTrue(result.requiresConfirmation)
    }

    @Test
    fun `safety guard allows benign navigation`() {
        val decision = AgentActionDecision(
            thought = "Open YouTube",
            action = AgentActionType.OPEN_APP,
            packageName = "com.google.android.youtube",
            humanSummary = "Opening YouTube..."
        )
        val result = SafetyGuardEngine.evaluate(decision, "com.aether.agent", "[]")
        assertFalse(result.requiresConfirmation)
    }

    @Test
    fun `heuristic planner opens Play Store for install command`() {
        val ctx = AgentPromptContext(
            goal = "install VLC",
            currentPackage = "com.aether.agent",
            screenTreeCompact = "[]"
        )
        val decision = OnDeviceHeuristicPlanner.plan(ctx)
        assertEquals(AgentActionType.PLAY_STORE_SEARCH, decision.action)
    }

    @Test
    fun `prompt builder strips markdown code fences`() {
        val raw = "```json\n{\"action\":\"DONE\"}\n```"
        assertEquals("{\"action\":\"DONE\"}", AgentPromptBuilder.extractJsonObject(raw))
    }
}
