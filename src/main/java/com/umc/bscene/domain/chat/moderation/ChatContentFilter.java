package com.umc.bscene.domain.chat.moderation;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Content classification only. The calling policy decides scope and sanctions. */
@Component
public class ChatContentFilter {
    public enum Rejection { NONE, LINK, PROFANITY }

    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}\\p{Cc}]");
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]");
    private static final Pattern LINK = Pattern.compile(
            "(?:[a-z][a-z0-9+.-]*://|www\\.|"
                    + "(?<![@\\p{L}\\p{N}_-])[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?"
                    + "(?:\\.[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?)*\\.[a-z]{2,63}(?![a-z])"
                    + "|(?<![0-9])(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?![0-9]))");
    // Deliberately small initial dictionary. Changes require false-positive regression tests.
    private static final String[] KOREAN_TERMS = {
            "씨발", "씨팔", "시발놈", "개새끼", "새끼야", "병신", "지랄", "좆", "ㅅㅂ", "ㅂㅅ"
    };
    private static final Pattern ENGLISH_PROFANITY = Pattern.compile(
            "(?<![a-z])(?:f[\\W_0-9]*u[\\W_0-9]*c[\\W_0-9]*k(?:ing|er|ers)?"
                    + "|s[\\W_0-9]*h[\\W_0-9]*i[\\W_0-9]*t)(?![a-z])");

    public Rejection classify(String content) {
        String folded = fold(content);
        String linkText = folded.replaceAll("\\s+", "");
        if (LINK.matcher(linkText).find()) return Rejection.LINK;

        String compact = duplicateKey(content).replaceAll("[0-9]", "");
        for (String term : KOREAN_TERMS) {
            if (compact.contains(duplicateKey(term))) return Rejection.PROFANITY;
        }
        // Avoid classifying ordinary words such as '시발점' and 'shitake' as profanity.
        if (folded.matches("(?s).*?(?<![가-힣])시[\\s\\p{Punct}0-9]*발(?![가-힣]).*")) {
            return Rejection.PROFANITY;
        }
        return ENGLISH_PROFANITY.matcher(folded).find() ? Rejection.PROFANITY : Rejection.NONE;
    }

    public String duplicateKey(String content) {
        return NON_WORD.matcher(fold(content)).replaceAll("");
    }

    private String fold(String content) {
        String normalized = Normalizer.normalize(content, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return INVISIBLE.matcher(normalized).replaceAll("");
    }
}
