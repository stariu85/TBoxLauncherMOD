package vad.dashing.tbox.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class CallerIdResolverTest {

    @Test
    fun classifyIncomingCallAnswer_recognizesAnswerVariants() {
        val samples = listOf(
            "Да",
            "да.",
            "Да, конечно!",
            "ага",
            "подними трубку",
            "ответить",
            "алло",
            "yes",
            "Yes, pick up.",
            "accept",
        )
        for (sample in samples) {
            assertEquals(
                "Expected ANSWER for '$sample'",
                IncomingCallVoiceAnswer.ANSWER,
                CallerIdResolver.classifyIncomingCallAnswer(sample),
            )
        }
    }

    @Test
    fun classifyIncomingCallAnswer_recognizesDeclineVariants() {
        val samples = listOf(
            "Нет",
            "нет.",
            "неа",
            "не надо",
            "не хочу",
            "не стоит",
            "отклони",
            "отклонить звонок",
            "сбрось",
            "скинь",
            "отмена",
            "отбой",
            "положи трубку",
            "no",
            "nope",
            "decline",
            "don't answer",
        )
        for (sample in samples) {
            assertEquals(
                "Expected DECLINE for '$sample'",
                IncomingCallVoiceAnswer.DECLINE,
                CallerIdResolver.classifyIncomingCallAnswer(sample),
            )
        }
    }

    @Test
    fun classifyIncomingCallAnswer_prioritizesDeclineOverAnswer() {
        assertEquals(
            IncomingCallVoiceAnswer.DECLINE,
            CallerIdResolver.classifyIncomingCallAnswer("нет не отвечай"),
        )
        assertEquals(
            IncomingCallVoiceAnswer.DECLINE,
            CallerIdResolver.classifyIncomingCallAnswer("не поднимай трубку"),
        )
        assertEquals(
            IncomingCallVoiceAnswer.DECLINE,
            CallerIdResolver.classifyIncomingCallAnswer("no, do not answer"),
        )
    }

    @Test
    fun classifyIncomingCallAnswer_returnsUnknownForNoiseOrEmpty() {
        assertEquals(IncomingCallVoiceAnswer.UNKNOWN, CallerIdResolver.classifyIncomingCallAnswer(""))
        assertEquals(IncomingCallVoiceAnswer.UNKNOWN, CallerIdResolver.classifyIncomingCallAnswer("   ...  "))
        assertEquals(IncomingCallVoiceAnswer.UNKNOWN, CallerIdResolver.classifyIncomingCallAnswer("кто это"))
        assertEquals(IncomingCallVoiceAnswer.UNKNOWN, CallerIdResolver.classifyIncomingCallAnswer("громкость выше"))
    }
}
