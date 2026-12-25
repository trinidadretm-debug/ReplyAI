package com.replyai.aiagent.provider

import com.replyai.domain.model.ChatTurn
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AnthropicProviderTest {
    private class FakeApi(val reply: String) : AiHttpApi {
        lateinit var body: JsonObject
        override suspend fun get(url: String, headers: Map<String, String>): JsonElement = error("no usado")
        override suspend fun post(url: String, headers: Map<String, String>, body: JsonElement): JsonElement {
            this.body = body.jsonObject
            return Json.parseToJsonElement(reply)
        }
    }

    private val ok = """{"stop_reason":"end_turn","content":[{"type":"thinking","thinking":""},{"type":"text","text":"Hola"}]}"""

    private fun send(model: String, reply: String = ok): Pair<FakeApi, RawCompletion> = runBlocking {
        val api = FakeApi(reply)
        api to AnthropicProvider(api).complete("https://x", "k", model, "sys", listOf(ChatTurn("user", "hola")), 0.4f, 400, false)
    }

    @Test fun `los modelos nuevos no reciben temperature y tienen margen para razonar`() {
        listOf("claude-opus-5-6", "claude-sonnet-5", "claude-haiku-5-5", "claude-opus-4-7", "claude-opus-4-8", "claude-fable-5-2", "claude-futuro-9").forEach {
            val (api, res) = send(it)
            assertFalse(it, "temperature" in api.body)
            assertEquals("low", api.body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
            assertTrue(api.body["max_tokens"]!!.jsonPrimitive.int > 400)
            assertEquals("Hola", res.text)
        }
    }

    @Test fun `los modelos anteriores conservan temperature`() {
        listOf("claude-haiku-4-5", "claude-haiku-4-5-20251001", "claude-sonnet-4-6", "claude-sonnet-4-20250514", "claude-3-5-haiku-20241022").forEach {
            val (api, _) = send(it)
            assertTrue(it, "temperature" in api.body)
            assertFalse(it, "output_config" in api.body)
            assertEquals(400, api.body["max_tokens"]!!.jsonPrimitive.int)
        }
    }

    @Test fun `un rechazo no se envia al cliente`() {
        assertThrows(IllegalStateException::class.java) {
            send("claude-opus-5-6", """{"stop_reason":"refusal","content":[{"type":"text","text":"a medias"}]}""")
        }
    }
}
