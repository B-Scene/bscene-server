package com.umc.bscene.domain.chat.moderation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ChatContentFilterTest {
    private final ChatContentFilter filter = new ChatContentFilter();

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com", "www.example.com", "example.com/path", "h t t p s : / / example.com",
            "ｈｔｔｐｓ：／／ｅｘａｍｐｌｅ．ｃｏｍ", "https://예시.kr", "127.0.0.1", "https://exa\u200bmple.com"})
    void rejectsLinks(String text) {
        assertThat(filter.classify(text)).isEqualTo(ChatContentFilter.Rejection.LINK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"씨발", "씨.발", "씨 1 발", "씨\u200b발", "개새끼", "ㅅㅂ", "ㅂ.ㅅ", "fuck", "f.u.c.k", "SHIT", "시 발"})
    void rejectsDictionaryTermsAndSimpleObfuscation(String text) {
        assertThat(filter.classify(text)).isEqualTo(ChatContentFilter.Rejection.PROFANITY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"공연 정말 좋아요!", "ㅋㅋ", "오늘 3.5점", "시발점", "shitake mushrooms", "안녕하세요", "good performance"})
    void keepsOrdinaryMessages(String text) {
        assertThat(filter.classify(text)).isEqualTo(ChatContentFilter.Rejection.NONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HELLO!", "h e l l o", "ｈｅｌｌｏ", "hel\u200blo"})
    void normalizesDuplicateComparisonKey(String text) {
        assertThat(filter.duplicateKey(text)).isEqualTo("hello");
    }
}
