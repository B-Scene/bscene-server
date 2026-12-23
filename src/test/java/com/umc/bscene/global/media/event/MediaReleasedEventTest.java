package com.umc.bscene.global.media.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MediaReleasedEventTest {

    @Test
    @DisplayName("이전에는 있고 이후에는 없는 주소만 담는다")
    void onlyRemovedUrls() {
        MediaReleasedEvent event = MediaReleasedEvent.of(
                Arrays.asList("https://m/a", "https://m/b", null, " ", "https://m/a"),
                List.of("https://m/b", "https://m/c"));

        assertThat(event.fileUrls()).containsExactly("https://m/a");
    }

    @Test
    @DisplayName("단일 값: 그대로 두거나 새로 채우면 비어 있고, 바꾸거나 지우면 이전 값을 담는다")
    void singleValue() {
        assertThat(MediaReleasedEvent.of("https://m/a", "https://m/a").isEmpty()).isTrue();
        assertThat(MediaReleasedEvent.of(null, "https://m/a").isEmpty()).isTrue();
        assertThat(MediaReleasedEvent.of("https://m/a", "https://m/b").fileUrls()).containsExactly("https://m/a");
        assertThat(MediaReleasedEvent.of("https://m/a", null).fileUrls()).containsExactly("https://m/a");
    }
}
