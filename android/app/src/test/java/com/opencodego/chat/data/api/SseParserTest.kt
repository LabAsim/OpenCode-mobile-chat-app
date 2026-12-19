package com.opencodego.chat.data.api

import com.opencodego.chat.data.model.ApiException
import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.StreamEvent
import com.opencodego.chat.data.model.UsageStats
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SseParserTest {

    private fun parseSse(protocol: ApiProtocol, raw: String): List<StreamEvent> {
        val sse = SseEventParser()
        val parser = ProtocolEventParser(protocol)
        val out = mutableListOf<StreamEvent>()
        raw.replace("\r\n", "\n").split("\n").forEach { line ->
            val event = sse.feed(line)
            if (event != null) out += parser.parse(event)
        }
        sse.finish()?.let { out += parser.parse(it) }
        return out
    }

    @Test
    fun sseParserCombinesDataLinesAndResetsEventName() {
        val parser = SseEventParser()
        assertEquals(null, parser.feed(": keep-alive"))
        assertEquals(null, parser.feed("event: message"))
        assertEquals(null, parser.feed("data: line one"))
        assertEquals(null, parser.feed("data: line two"))
        val event = parser.feed("")
        assertEquals("message", event?.event)
        assertEquals("line one\nline two", event?.data)
        assertEquals(null, parser.feed("data: next"))
        val second = parser.feed("")
        assertEquals(null, second?.event)
        assertEquals("next", second?.data)
    }

    @Test
    fun sseParserFlushesAtEndOfStream() {
        val parser = SseEventParser()
        assertEquals(null, parser.feed("data: trailing"))
        val event = parser.finish()
        assertEquals("trailing", event?.data)
    }

    @Test
    fun chatCompletionsStreamProducesTextReasoningUsageAndFinish() {
        val raw = """
            data: {"choices":[{"delta":{"role":"assistant","reasoning_content":"Let me "}}]}

            data: {"choices":[{"delta":{"reasoning_content":"think."}}]}

            data: {"choices":[{"delta":{"content":"Hello"}}]}

            data: {"choices":[{"delta":{"content":" world"}}]}

            data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":4,"cost":0.00049,"opencode":{"allowance":0.0012}}}

            data: [DONE]

        """.trimIndent()
        val events = parseSse(ApiProtocol.CHAT_COMPLETIONS, raw)
        assertEquals(
            listOf(
                StreamEvent.TextDelta("Hello"),
                StreamEvent.TextDelta(" world"),
                StreamEvent.ReasoningDelta("Let me "),
                StreamEvent.ReasoningDelta("think."),
                StreamEvent.UsageUpdate(UsageStats(10, 4, 0.00049, 0.0012)),
                StreamEvent.Finished("stop")
            ).sortedBy { it.toString() },
            events.sortedBy { it.toString() }
        )
    }

    @Test
    fun chatCompletionsHandlesArrayContentAndReasoningAlias() {
        val raw = """
            data: {"choices":[{"delta":{"content":[{"type":"text","text":"A"}],"reasoning":"R"}}]}

            data: [DONE]
        """.trimIndent()
        val events = parseSse(ApiProtocol.CHAT_COMPLETIONS, raw)
        assertTrue(events.contains(StreamEvent.TextDelta("A")))
        assertTrue(events.contains(StreamEvent.ReasoningDelta("R")))
        assertTrue(events.contains(StreamEvent.Finished(null)))
    }

    @Test
    fun responsesStreamProducesReasoningTextUsageAndSingleFinished() {
        val raw = """
            event: response.created
            data: {"type":"response.created","response":{"id":"resp_1","status":"in_progress"}}

            event: response.reasoning_summary_text.delta
            data: {"type":"response.reasoning_summary_text.delta","delta":"Plan"}

            event: response.output_text.delta
            data: {"type":"response.output_text.delta","delta":"Hi"}

            event: response.output_text.delta
            data: {"type":"response.output_text.delta","delta":" there"}

            event: response.output_text.done
            data: {"type":"response.output_text.done","text":"Hi there"}

            event: response.completed
            data: {"type":"response.completed","response":{"status":"completed","usage":{"input_tokens":12,"output_tokens":5}}}

            data: [DONE]
        """.trimIndent()
        val events = parseSse(ApiProtocol.RESPONSES, raw)
        assertEquals(1, events.count { it is StreamEvent.Finished })
        assertTrue(events.contains(StreamEvent.ReasoningDelta("Plan")))
        assertTrue(events.contains(StreamEvent.TextDelta("Hi")))
        assertTrue(events.contains(StreamEvent.TextDelta(" there")))
        assertTrue(events.contains(StreamEvent.UsageUpdate(UsageStats(inputTokens = 12, outputTokens = 5))))
        assertTrue(events.contains(StreamEvent.Finished("completed")))
    }

    @Test
    fun responsesIncompleteThrowsHelpfulErrorAfterUsage() {
        val raw = """
            data: {"type":"response.output_text.delta","delta":"Partial"}

            data: {"type":"response.incomplete","response":{"status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"usage":{"input_tokens":3,"output_tokens":9}}}

        """.trimIndent()
        try {
            parseSse(ApiProtocol.RESPONSES, raw)
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("maximum output length"))
        }
    }

    @Test
    fun responsesFailedAndErrorEventsThrow() {
        try {
            parseSse(
                ApiProtocol.RESPONSES,
                "data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"message\":\"Upstream exploded\"}}}\n\n"
            )
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals("Upstream exploded", e.message)
        }
        try {
            parseSse(ApiProtocol.RESPONSES, "event: error\ndata: {\"type\":\"error\",\"message\":\"Bad request\"}\n\n")
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("Bad request") || e.message!!.contains("Streaming error"))
        }
    }

    @Test
    fun anthropicMessagesStreamMergesUsageAndThinking() {
        val raw = """
            event: message_start
            data: {"type":"message_start","message":{"id":"msg_1","usage":{"input_tokens":20,"output_tokens":1}}}

            event: content_block_start
            data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Hmm"}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Answer"}}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":7}}

            event: message_stop
            data: {"type":"message_stop"}

        """.trimIndent()
        val events = parseSse(ApiProtocol.MESSAGES, raw)
        assertTrue(events.contains(StreamEvent.ReasoningDelta("Hmm")))
        assertTrue(events.contains(StreamEvent.TextDelta("Answer")))
        assertTrue(events.contains(StreamEvent.Finished("end_turn")))
        val merged = events.filterIsInstance<StreamEvent.UsageUpdate>().fold(UsageStats()) { acc, u -> acc.merge(u.usage) }
        assertEquals(20, merged.inputTokens)
        assertEquals(7, merged.outputTokens)
    }

    @Test
    fun anthropicErrorEventThrowsServerMessage() {
        try {
            parseSse(
                ApiProtocol.MESSAGES,
                "event: error\ndata: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}\n\n"
            )
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals("Overloaded", e.message)
        }
    }

    @Test
    fun interactionsStreamParsesThoughtTextAndUsage() {
        val raw = """
            event: interaction.created
            data: {"event_type":"interaction.created","interaction":{"id":"v1_x","status":"in_progress"}}

            event: step.start
            data: {"event_type":"step.start","index":0,"step":{"type":"thought"}}

            event: step.delta
            data: {"event_type":"step.delta","index":0,"delta":{"type":"thought_summary","content":{"type":"text","text":"Considering"}}}

            event: step.delta
            data: {"event_type":"step.delta","index":1,"delta":{"type":"text","text":"Hello"}}

            event: step.delta
            data: {"event_type":"step.delta","index":1,"delta":{"type":"signature","signature":"abc"}}

            event: interaction.completed
            data: {"event_type":"interaction.completed","interaction":{"id":"v1_x","status":"completed","usage":{"total_input_tokens":11,"total_output_tokens":3,"total_thought_tokens":5}}}

            event: done
            data: [DONE]

        """.trimIndent()
        val events = parseSse(ApiProtocol.INTERACTIONS, raw)
        assertEquals(1, events.count { it is StreamEvent.Finished })
        assertTrue(events.contains(StreamEvent.ReasoningDelta("Considering")))
        assertTrue(events.contains(StreamEvent.TextDelta("Hello")))
        assertTrue(
            events.contains(
                StreamEvent.UsageUpdate(UsageStats(inputTokens = 11, outputTokens = 3))
            )
        )
        assertTrue(events.contains(StreamEvent.Finished("completed")))
    }

    @Test
    fun interactionsIncompleteAndFailedStatusesThrow() {
        try {
            parseSse(
                ApiProtocol.INTERACTIONS,
                "data: {\"event_type\":\"interaction.completed\",\"interaction\":{\"status\":\"incomplete\"}}\n\n"
            )
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("cut off"))
        }
        try {
            parseSse(
                ApiProtocol.INTERACTIONS,
                "data: {\"event_type\":\"interaction.completed\",\"interaction\":{\"status\":\"failed\",\"error\":{\"message\":\"Boom\"}}}\n\n"
            )
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals("Boom", e.message)
        }
    }

    @Test
    fun interactionsErrorEventThrows() {
        try {
            parseSse(
                ApiProtocol.INTERACTIONS,
                "event: error\ndata: {\"event_type\":\"error\",\"error\":{\"message\":\"Deadline expired\",\"code\":\"gateway_timeout\"}}\n\n"
            )
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals("Deadline expired", e.message)
        }
    }

    @Test
    fun malformedChunksAreIgnoredButPlainErrorEventThrows() {
        val events = parseSse(ApiProtocol.CHAT_COMPLETIONS, "data: not-json\n\ndata: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\n")
        assertEquals(listOf(StreamEvent.TextDelta("ok")), events)
        try {
            parseSse(ApiProtocol.CHAT_COMPLETIONS, "event: error\ndata: upstream went away\n\n")
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("upstream went away"))
        }
    }

    @Test
    fun nonStreamingFullResponsesAreSupported() {
        val chat = AppJson.parseToJsonElement(
            """{"choices":[{"message":{"role":"assistant","content":"Full answer","reasoning_content":"Because"},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":2}}"""
        ) as JsonObject
        val chatEvents = ProtocolEventParser(ApiProtocol.CHAT_COMPLETIONS).parseFullResponse(chat)
        assertTrue(chatEvents.contains(StreamEvent.TextDelta("Full answer")))
        assertTrue(chatEvents.contains(StreamEvent.ReasoningDelta("Because")))
        assertTrue(chatEvents.contains(StreamEvent.UsageUpdate(UsageStats(3, 2))))
        assertTrue(chatEvents.last() is StreamEvent.Finished)

        val anthropic = AppJson.parseToJsonElement(
            """{"content":[{"type":"thinking","thinking":"Deep"},{"type":"text","text":"Result"}],"stop_reason":"end_turn","usage":{"input_tokens":8,"output_tokens":4}}"""
        ) as JsonObject
        val anthropicEvents = ProtocolEventParser(ApiProtocol.MESSAGES).parseFullResponse(anthropic)
        assertTrue(anthropicEvents.contains(StreamEvent.ReasoningDelta("Deep")))
        assertTrue(anthropicEvents.contains(StreamEvent.TextDelta("Result")))
        assertTrue(anthropicEvents.contains(StreamEvent.Finished("end_turn")))

        val responses = AppJson.parseToJsonElement(
            """{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"From output"}]}],"usage":{"input_tokens":5,"output_tokens":6}}"""
        ) as JsonObject
        val responsesEvents = ProtocolEventParser(ApiProtocol.RESPONSES).parseFullResponse(responses)
        assertTrue(responsesEvents.contains(StreamEvent.TextDelta("From output")))
        assertTrue(responsesEvents.contains(StreamEvent.UsageUpdate(UsageStats(5, 6))))

        val interactions = AppJson.parseToJsonElement(
            """{"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":"Interaction text"}]}],"usage":{"total_input_tokens":9,"total_output_tokens":2}}"""
        ) as JsonObject
        val interactionsEvents = ProtocolEventParser(ApiProtocol.INTERACTIONS).parseFullResponse(interactions)
        assertTrue(interactionsEvents.contains(StreamEvent.TextDelta("Interaction text")))
        assertTrue(interactionsEvents.contains(StreamEvent.UsageUpdate(UsageStats(9, 2))))
    }

    @Test
    fun errorEnvelopeInJsonResponseThrows() {
        val error = AppJson.parseToJsonElement("""{"type":"error","error":{"type":"EntitlementError","message":"OpenCode Go subscription required."}}""") as JsonObject
        try {
            ProtocolEventParser(ApiProtocol.CHAT_COMPLETIONS).parseFullResponse(error)
            fail("Expected ApiException")
        } catch (e: ApiException) {
            assertEquals("OpenCode Go subscription required.", e.message)
        }
    }

    @Test
    fun sseParserTrimsCarriageReturns() {
        val parser = SseEventParser()
        assertEquals(null, parser.feed("data: hello\r"))
        val event = parser.feed("\r")
        assertEquals("hello", event?.data)
        assertFalse(event!!.data.contains("\r"))
    }
}
