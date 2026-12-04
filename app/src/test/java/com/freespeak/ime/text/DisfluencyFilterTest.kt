package com.freespeak.ime.text

import com.freespeak.ime.data.UserSettings
import com.freespeak.ime.engine.AsrInferenceOptions
import com.freespeak.ime.engine.forModel
import com.freespeak.ime.itn.ItnPack
import com.freespeak.ime.itn.NemoItnProcessor
import com.freespeak.ime.model.BuiltinModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DisfluencyFilterTest {

    @Test
    fun `default user setting enables filler word removal and respects Fluid Clean Mode`() {
        assertTrue(UserSettings().removeFillerWordsEnabled)

        val fluid = BuiltinModelCatalog.models.first { it.id == "fluid-speech-pro-int8" }
        val qwen = BuiltinModelCatalog.models.first { it.id == "qwen3-asr-0.6b-int8" }

        val fluidOpts = AsrInferenceOptions(fluidCleanMode = true, removeFillerWordsEnabled = true).forModel(fluid)
        assertTrue(fluidOpts.fluidCleanMode)
        assertTrue(fluidOpts.removeFillerWordsEnabled)

        val qwenOpts = AsrInferenceOptions(fluidCleanMode = true, removeFillerWordsEnabled = true).forModel(qwen)
        assertFalse(qwenOpts.fluidCleanMode)
    }

    @Test
    fun `clean text without fillers or stutters returns exact same string reference`() {
        val en = "The quick brown fox jumps over the lazy dog."
        val zh = "今天天气真不错，我们下午去公园散步吧！"
        assertSame(en, DisfluencyFilter.clean(en, "en"))
        assertSame(zh, DisfluencyFilter.clean(zh, "zh"))
    }

    @Test
    fun `removes English hesitation words and fixes capitalization and punctuation`() {
        assertEquals(
            "I think we should leave now.",
            DisfluencyFilter.clean("Uh, I think we should leave now.", "en"),
        )
        assertEquals(
            "This is a great idea.",
            DisfluencyFilter.clean("Um, this is a great idea.", "en"),
        )
        assertEquals(
            "Let me check the schedule.",
            DisfluencyFilter.clean("Uh. Let me check the schedule.", "en"),
        )
        assertEquals(
            "What time is the meeting?",
            DisfluencyFilter.clean("Hmm... what time is the meeting?", "en"),
        )
        assertEquals(
            "iPhone batteries last all day.",
            DisfluencyFilter.clean("Uh, iPhone batteries last all day.", "en"),
        )
        assertEquals(
            "I was thinking about that.",
            DisfluencyFilter.clean("I was, uh, thinking about that.", "en"),
        )
        assertEquals(
            "Yes, I agree with you.",
            DisfluencyFilter.clean("Yes, uh, I agree with you.", "en"),
        )
        assertEquals(
            "If it rains tomorrow, we will stay home.",
            DisfluencyFilter.clean("If it rains tomorrow, um, we will stay home.", "en"),
        )
        assertEquals(
            "I want to go home.",
            DisfluencyFilter.clean("I want to uh, go home, um.", "en"),
        )
        assertEquals(
            "First point, second point, third point.",
            DisfluencyFilter.clean("Uh, um, first point, uh, second point, hmm, erm, third point.", "en"),
        )
    }

    @Test
    fun `protects English acronyms compounds quotes questions units and standalone fillers`() {
        // Acronyms
        assertEquals("Take him to the ER immediately.", DisfluencyFilter.clean("Take him to the ER immediately.", "en"))
        assertEquals("She graduated from UM last spring.", DisfluencyFilter.clean("She graduated from UM last spring.", "en"))
        assertEquals("He teaches at UH.", DisfluencyFilter.clean("He teaches at UH.", "en"))

        // Hyphenated lexical interjections & domains
        assertEquals("Uh-oh, something broke!", DisfluencyFilter.clean("Uh-oh, something broke!", "en"))
        assertEquals("Uh-huh, sounds good to me.", DisfluencyFilter.clean("Uh-huh, sounds good to me.", "en"))
        assertEquals("Visit um.org for details.", DisfluencyFilter.clean("Visit um.org for details.", "en"))

        // Quoted metalinguistic mentions
        assertEquals("Try not to say \"uh\" or 'um' during the talk.",
            DisfluencyFilter.clean("Try not to say \"uh\" or 'um' during the talk.", "en"))

        // Interrogative / exclamatory interjections
        assertEquals("Uh? What did you say?", DisfluencyFilter.clean("Uh? What did you say?", "en"))
        assertEquals("Hm? Are you sure?", DisfluencyFilter.clean("Hm? Are you sure?", "en"))

        // Measurement unit "hm" after digits
        assertEquals("The field is 5 hm wide.", DisfluencyFilter.clean("The field is 5 hm wide.", "en"))

        // Ambiguous discourse words must never be deleted
        assertEquals("Well, I like it, so let's actually keep it.",
            DisfluencyFilter.clean("Well, I like it, so let's actually keep it.", "en"))

        // Standalone filler utterances must never become empty
        assertEquals("Hmm.", DisfluencyFilter.clean("Hmm.", "en"))
        assertEquals("Uh...", DisfluencyFilter.clean("Uh...", "en"))
        assertEquals("Um", DisfluencyFilter.clean("Um", "en"))
    }

    @Test
    fun `removes Chinese fillers while preserving real words affirmatives and Cantonese negation`() {
        assertEquals(
            "我想问一下这个问题。",
            DisfluencyFilter.clean("呃，我想问一下这个问题。", "zh"),
        )
        assertEquals(
            "我今天想去超市买点东西。",
            DisfluencyFilter.clean("我今天呃，想去超市买点东西。", "zh"),
        )
        assertEquals(
            "我觉得这个方案很不错。",
            DisfluencyFilter.clean("我觉得，嗯，这个方案很不错。", "zh"),
        )
        assertEquals(
            "我想问一下明天几点开会？",
            DisfluencyFilter.clean("呃，嗯，我想问一下明天几点开会？", "zh"),
        )
        assertEquals(
            "如果明天不下雨，我们就去爬山。",
            DisfluencyFilter.clean("如果明天不下雨，呃，我们就去爬山。", "zh"),
        )
        assertEquals(
            "苹果、香蕉、橘子",
            DisfluencyFilter.clean("苹果、呃、香蕉、嗯、橘子", "zh"),
        )
        assertEquals(
            "我想问一下，这个怎么弄。",
            DisfluencyFilter.clean("额，我想问一下，额，这个怎么弄。", "zh"),
        )
        assertEquals(
            "我想问一下。",
            DisfluencyFilter.clean("我想，额，问一下。", "zh"),
        )
        assertEquals(
            "我想去看看。",
            DisfluencyFilter.clean("呃。我想去看看。呃。", "zh"),
        )

        // Must preserve real words containing 额 or 呃
        assertEquals("账户余额不足，总金额是五百元，名额有限，额头有点烫。",
            DisfluencyFilter.clean("账户余额不足，总金额是五百元，名额有限，额头有点烫。", "zh"))
        assertEquals("频繁呃逆需要就医。", DisfluencyFilter.clean("频繁呃逆需要就医。", "zh"))

        // Must preserve standalone and sentence-initial affirmative 嗯, questions, quotes, and Cantonese 唔
        assertEquals("嗯", DisfluencyFilter.clean("嗯", "zh"))
        assertEquals("嗯。", DisfluencyFilter.clean("嗯。", "zh"))
        assertEquals("嗯？你说什么？", DisfluencyFilter.clean("嗯？你说什么？", "zh"))
        assertEquals("嗯，好的，没问题。", DisfluencyFilter.clean("嗯，好的，没问题。", "zh"))
        assertEquals("好的。嗯，我们出发吧。", DisfluencyFilter.clean("好的。嗯，我们出发吧。", "zh"))
        assertEquals("演讲时不要总说「呃」。", DisfluencyFilter.clean("演讲时不要总说「呃」。", "zh"))
        assertEquals("唔好意思，我唔知呢件事，唔该晒！",
            DisfluencyFilter.clean("唔好意思，我唔知呢件事，唔该晒！", "yue"))
        assertEquals("那个，我觉得就是这样啊。", DisfluencyFilter.clean("那个，我觉得就是这样啊。", "zh"))
    }

    @Test
    fun `handles German French Spanish Portuguese and Japanese fillers without deleting lexical um or er`() {
        // German: removes äh / ähm, NEVER deletes "um" or "er"
        assertEquals(
            "Um 8 Uhr komme ich, um dir zu helfen.",
            DisfluencyFilter.clean("Äh, um 8 Uhr komme ich, ähm, um dir zu helfen.", "de"),
        )
        assertEquals(
            "Er geht heute nach Hause.",
            DisfluencyFilter.clean("Er geht heute nach Hause.", "de"),
        )

        // Portuguese: NEVER deletes "um" or "em"
        assertEquals(
            "Quero um café e um pão em casa.",
            DisfluencyFilter.clean("Uh, quero um café e um pão em casa.", "pt"),
        )

        // Auto mode with German or Portuguese in preferredLanguages protects single-m "um"
        assertEquals(
            "Wir treffen uns um 9 Uhr.",
            DisfluencyFilter.clean("Uh, wir treffen uns um 9 Uhr.", "auto", preferredLanguages = setOf("de", "en")),
        )
        assertEquals(
            "Eu quero um livro.",
            DisfluencyFilter.clean("Hmm, eu quero um livro.", "auto", preferredLanguages = setOf("pt", "en")),
        )
        // Auto mode with Chinese + English (no de/pt) removes "um"
        assertEquals(
            "I need a coffee.",
            DisfluencyFilter.clean("Um, I need a coffee.", "auto", preferredLanguages = setOf("zh", "en")),
        )

        // French: removes "euh", preserves "eu" (past participle of avoir)
        assertEquals(
            "Je pense que j'ai eu de la chance.",
            DisfluencyFilter.clean("Euh, je pense que, euh, j'ai eu de la chance.", "fr"),
        )

        // Spanish: removes clause-start/mid-sentence "eh," / "emm", preserves question tag "¿eh?"
        assertEquals(
            "Quiero ir al cine mañana.",
            DisfluencyFilter.clean("Eh, quiero, emm, ir al cine mañana.", "es"),
        )
        assertEquals(
            "Vamos a la playa, ¿eh?",
            DisfluencyFilter.clean("Vamos a la playa, ¿eh?", "es"),
        )

        // Japanese: removes えーと / えっと、 / あのー / えー、 / んー、 while protecting あの / えっとう / うーん
        assertEquals(
            "明日は東京に行きます。",
            DisfluencyFilter.clean("えーと、明日は、あのー、東京に行きます。", "ja"),
        )
        assertEquals(
            "本日の議題はこちらです。",
            DisfluencyFilter.clean("えっと、本日の、えー、議題はこちらです。", "ja"),
        )
        assertEquals(
            "あの人は冬をえっとうする計画です。",
            DisfluencyFilter.clean("あの人は冬をえっとうする計画です。", "ja"),
        )
        assertEquals("うーん。", DisfluencyFilter.clean("うーん。", "ja"))
    }

    @Test
    fun `collapses English and European stutters while preserving valid grammar and emphatic repeats`() {
        assertEquals("I think we should go.", DisfluencyFilter.clean("I I think we should go.", "en"))
        assertEquals("I think we should go.", DisfluencyFilter.clean("I, uh, I think we should go.", "en"))
        assertEquals("The book is on the table.", DisfluencyFilter.clean("The, the book is on the, the table.", "en"))
        assertEquals("A cat jumped.", DisfluencyFilter.clean("Uh, the, the cat jumped.", "en").replace("The", "A"))
        assertEquals("The cat jumped.", DisfluencyFilter.clean("Uh, the, the cat jumped.", "en"))
        assertEquals("I want to ask a question.", DisfluencyFilter.clean("I want to, I want to ask a question.", "en"))
        assertEquals("We need to check the logs.", DisfluencyFilter.clean("We need to, uh, we need to check the logs.", "en"))
        assertEquals("I'm sorry about that.", DisfluencyFilter.clean("I'm, I'm sorry about that.", "en"))

        // Grammar & emphatic protections
        assertEquals("I know that that is true, and she had had enough.",
            DisfluencyFilter.clean("I know that that is true, and she had had enough.", "en"))
        assertEquals("It is very, very cold and really really far.",
            DisfluencyFilter.clean("It is very, very cold and really really far.", "en"))
        assertEquals("No, no, no, wait wait!", DisfluencyFilter.clean("No, no, no, wait wait!", "en"))
        assertEquals("Thank you, thank you!", DisfluencyFilter.clean("Thank you, thank you!", "en"))
        assertEquals("I know, I know.", DisfluencyFilter.clean("I know, I know.", "en"))
        assertEquals("We flew to Bora Bora from New York, New York.",
            DisfluencyFilter.clean("We flew to Bora Bora from New York, New York.", "en"))
        assertEquals("Split it fifty-fifty and say bye-bye.",
            DisfluencyFilter.clean("Split it fifty-fifty and say bye-bye.", "en"))
        assertEquals("The score was 10 10 in group A, A.",
            DisfluencyFilter.clean("The score was 10 10 in group A, A.", "en"))

        // German & French grammatical double words
        assertEquals("Die Katze, die die Maus jagt, und das Auto, das das Kind sieht.",
            DisfluencyFilter.clean("Die Katze, die die Maus jagt, und das Auto, das das Kind sieht.", "de"))
        assertEquals("Il faut faire faire cela avant que nous nous voyions.",
            DisfluencyFilter.clean("Il faut faire faire cela avant que nous nous voyions.", "fr"))
    }

    @Test
    fun `collapses Chinese and Japanese stutters while preserving AA ABAB and cross-clause boundaries`() {
        assertEquals("我想问一下这个问题。", DisfluencyFilter.clean("我，我想问一下这个问题。", "zh"))
        assertEquals("我想问一下这个问题。", DisfluencyFilter.clean("我，呃，我想问一下这个问题。", "zh"))
        assertEquals("我想问一下。", DisfluencyFilter.clean("我我想问一下。", "zh"))
        assertEquals("今天我想去。", DisfluencyFilter.clean("今天我我我想去。", "zh"))
        assertEquals("这个皮包你还想不想买了？", DisfluencyFilter.clean("这个皮包你还还还还还想不想买了？", "zh"))
        assertEquals("这个皮包你还想不想买了？", DisfluencyFilter.clean("这个皮包你还，还，还，还想不想买了？", "zh"))
        assertEquals("你怎么还没来？", DisfluencyFilter.clean("你怎怎怎么还没来？", "zh"))
        assertEquals("这个不太好吧。", DisfluencyFilter.clean("这个不不不太好吧。", "zh"))
        assertEquals("我想问一下。", DisfluencyFilter.clean("我想问一下我想问一下。", "zh"))
        assertEquals("这个怎么弄？", DisfluencyFilter.clean("这这个怎么弄？", "zh"))
        assertEquals("这个方案很好。", DisfluencyFilter.clean("这个，这个方案很好。", "zh"))
        assertEquals("我觉得这个方案很好。", DisfluencyFilter.clean("我觉得，我觉得这个方案很好。", "zh"))
        assertEquals("我觉得这个方案很好。", DisfluencyFilter.clean("我觉得我觉得这个方案很好。", "zh"))
        assertEquals("私は東京に行きます。", DisfluencyFilter.clean("私、えーと、私は東京に行きます。", "ja"))
        assertEquals("これは何ですか？", DisfluencyFilter.clean("これは、これは何ですか？", "ja"))

        // Must preserve Chinese AA, ABAB verb reduplication, cross-clause coincidences, and conversational repeats
        assertEquals("你先看看，我们再商量商量、研究研究、考虑考虑。",
            DisfluencyFilter.clean("你先看看，我们再商量商量、研究研究、考虑考虑。", "zh"))
        assertEquals("喜欢我，我也喜欢你；你帮我我帮你。",
            DisfluencyFilter.clean("喜欢我，我也喜欢你；你帮我我帮你。", "zh"))
        assertEquals("我先给你，给你妈再买一个。",
            DisfluencyFilter.clean("我先给你，给你妈再买一个。", "zh"))
        assertEquals("那那个人是谁？", DisfluencyFilter.clean("那那个人是谁？", "zh"))
        assertEquals("对，对不起，不是，不是这样的！",
            DisfluencyFilter.clean("对，对不起，不是，不是这样的！", "zh"))
        assertEquals("在，在家呢！", DisfluencyFilter.clean("在，在家呢！", "zh"))
        assertEquals("对对对，好好好，不不不，哈哈哈！",
            DisfluencyFilter.clean("对对对，好好好，不不不，哈哈哈！", "zh"))
        assertEquals("好，好，好，我知道了。",
            DisfluencyFilter.clean("好，好，好，我知道了。", "zh"))
        assertEquals("谢谢谢老师，天天天蓝。",
            DisfluencyFilter.clean("谢谢谢老师，天天天蓝。", "zh"))
        assertEquals("不好意思不好意思。",
            DisfluencyFilter.clean("不好意思不好意思。", "zh"))
        assertEquals("谢谢，谢谢。可以，可以。",
            DisfluencyFilter.clean("谢谢，谢谢。可以，可以。", "zh"))
        assertEquals("はい、はい、いろいろあります。",
            DisfluencyFilter.clean("はい、はい、いろいろあります。", "ja"))
    }

    @Test
    fun `handles bilingual code-switching and enables seamless ITN normalization`() {
        assertEquals(
            "我觉得这个 API 设计得很好。",
            DisfluencyFilter.clean("Uh, 我觉得，呃，这个 um API 设计得很好。", "auto", setOf("zh", "en")),
        )
        assertEquals(
            "我想去买 the book。",
            DisfluencyFilter.clean("我，uh，我想去买 the the book。", "auto", setOf("zh", "en")),
        )

        // Verify filler removal before ITN repairs interrupted spoken numbers ("twenty, uh, five" -> "25")
        val enPack = ItnPack("en", "rev-1", emptyList(), ItnPack.ENGINE_NEMO)
        val itn = NemoItnProcessor(
            withInstalledPack = { lang, block -> if (lang == "en") block(enPack, File(".")) else null },
            rewriter = { _, classify, input ->
                if (classify) {
                    if (input == "It costs twenty five dollars.") {
                        """tokens { name: "It" } tokens { name: "costs" } tokens { money { integer_part: "25" currency: "$" } } tokens { name: "." }"""
                    } else null
                } else {
                    if (input == """tokens { money { integer_part: "25" currency: "$" } }""") "$25" else null
                }
            },
        )
        val cleaned = DisfluencyFilter.clean("Uh, it costs, um, twenty, uh, five dollars.", "en")
        assertEquals("It costs twenty five dollars.", cleaned)
        assertEquals("It costs $25.", itn.normalize(cleaned, "en"))
    }
}
