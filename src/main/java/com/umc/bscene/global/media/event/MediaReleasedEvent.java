package com.umc.bscene.global.media.event;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 게시물 삭제, 사진 교체·삭제로 더 이상 쓰지 않게 된 파일 주소.
 * 같은 트랜잭션 안에서 삭제 후보로 기록되므로 요청이 롤백되면 함께 취소된다.
 */
public record MediaReleasedEvent(List<String> fileUrls) {

    // before에는 있었지만 after에는 없는 주소만 담는다
    public static MediaReleasedEvent of(Collection<String> before, Collection<String> after) {
        Set<String> released = new LinkedHashSet<>();
        before.stream().filter(Objects::nonNull).filter(url -> !url.isBlank()).forEach(released::add);
        after.stream().filter(Objects::nonNull).forEach(released::remove);
        return new MediaReleasedEvent(List.copyOf(released));
    }

    public static MediaReleasedEvent of(String before, String after) {
        return of(before == null ? List.of() : List.of(before), after == null ? List.of() : List.of(after));
    }

    public boolean isEmpty() {
        return fileUrls.isEmpty();
    }
}
