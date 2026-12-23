package com.umc.bscene.global.media.service;

import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 고아 파일 정리 가드.
 *
 * 정리 작업(MediaCleanupService)은 MediaReferenceChecker.REFERENCES에 적힌 컬럼만 보고
 * "아무 데서도 안 쓰는 파일"을 판단해 스토리지에서 지운다.
 * 그래서 파일 주소를 저장하는 컬럼을 새로 만들고 목록에 넣지 않으면, 그 컬럼이 쓰는 파일이 24시간 뒤 지워진다.
 * 이 실수는 컴파일러도 일반 테스트도 잡지 못하므로 엔티티를 훑어 강제한다.
 *
 * 규칙:
 * 1) 엔티티의 String 필드 중 이름이 파일 주소처럼 보이는 것(url, image, thumbnail, poster, video, photo, file, media)은
 *    REFERENCES에 있거나, 우리 스토리지 파일이 아니라는 이유와 함께 NOT_STORAGE_FILES에 있어야 한다.
 * 2) REFERENCES의 항목은 실제 엔티티 필드를 가리켜야 한다 (이름이 바뀌면 참조 확인이 조용히 깨지므로).
 */
class MediaReferenceCoverageTest {

    private static final String BASE_PACKAGE = "com/umc/bscene";

    private static final Pattern FILE_LIKE_NAME = Pattern.compile(
            "(?i).*(url|image|thumbnail|poster|video|photo|file|media).*");

    // 파일 주소처럼 보이지만 우리 스토리지 파일이 아닌 컬럼 (이유를 함께 적는다)
    private static final Map<String, String> NOT_STORAGE_FILES = Map.of(
            "MusicLink.spotifyUrl", "외부 음악 플랫폼 링크",
            "MusicLink.youtubeUrl", "외부 음악 플랫폼 링크",
            "MusicLink.soundcloudUrl", "외부 음악 플랫폼 링크",
            "MusicLink.etcUrl", "외부 음악 플랫폼 링크",
            "MusicLink.otherUrl", "외부 음악 플랫폼 링크"
    );

    @Test
    void 파일_주소를_저장하는_컬럼은_모두_참조_확인_목록에_있어야_한다() throws Exception {
        List<Class<?>> entities = findEntities();
        // 스캔 자체가 무너지면(패키지 구조 변경 등) 규칙이 조용히 무력화되므로 하한선을 건다
        assertThat(entities).hasSizeGreaterThan(20);

        Set<String> missing = new TreeSet<>();
        for (Class<?> entity : entities) {
            for (Field field : entity.getDeclaredFields()) {
                String column = entity.getSimpleName() + "." + field.getName();
                if (field.getType() == String.class
                        && FILE_LIKE_NAME.matcher(field.getName()).matches()
                        && !MediaReferenceChecker.REFERENCES.contains(column)
                        && !NOT_STORAGE_FILES.containsKey(column)) {
                    missing.add(column);
                }
            }
        }

        assertThat(missing)
                .withFailMessage("""
                        파일 주소처럼 보이는 컬럼이 고아 파일 정리의 참조 확인 목록에 없습니다: %s

                        이대로 두면 이 컬럼이 쓰는 업로드 파일을 정리 작업이 "안 쓰는 파일"로 보고 24시간 뒤 지웁니다.

                        해결 방법 (둘 중 하나):
                        1) 업로드 URL로 올린 파일 주소를 저장한다면 MediaReferenceChecker.REFERENCES에 "엔티티.필드"를 추가하세요.
                        2) 외부 링크 등 우리 스토리지 파일이 아니라면 이 테스트의 NOT_STORAGE_FILES에 이유와 함께 추가하세요.
                        """, missing)
                .isEmpty();
    }

    @Test
    void 참조_확인_목록의_항목은_실제_엔티티_필드를_가리켜야_한다() throws Exception {
        List<Class<?>> entities = findEntities();

        List<String> broken = new ArrayList<>();
        for (String reference : MediaReferenceChecker.REFERENCES) {
            String[] parts = reference.split("\\.");
            boolean exists = entities.stream()
                    .filter(entity -> entity.getSimpleName().equals(parts[0]))
                    .anyMatch(entity -> hasField(entity, parts[1]));
            if (!exists) {
                broken.add(reference);
            }
        }

        assertThat(broken)
                .withFailMessage("MediaReferenceChecker.REFERENCES에 없는 엔티티·필드가 있습니다 (이름 변경 확인): %s", broken)
                .isEmpty();
    }

    private static boolean hasField(Class<?> entity, String name) {
        try {
            entity.getDeclaredField(name);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }

    private static List<Class<?>> findEntities() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        SimpleMetadataReaderFactory metadataReaderFactory = new SimpleMetadataReaderFactory();
        Resource[] resources = resolver.getResources("classpath*:" + BASE_PACKAGE + "/**/*.class");

        List<Class<?>> entities = new ArrayList<>();
        for (Resource resource : resources) {
            AnnotationMetadata metadata = metadataReaderFactory.getMetadataReader(resource).getAnnotationMetadata();
            if (metadata.hasAnnotation(Entity.class.getName())) {
                entities.add(Class.forName(metadata.getClassName()));
            }
        }
        return entities;
    }
}
