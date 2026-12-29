package com.umc.bscene.domain.session.dto.application.request;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.metadata.BeanDescriptor;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SessionApplicationRequestValidationTest {

    @Test
    void createAndUpdateAllowThreeCareersAndLinksButRejectFour() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        for (Class<?> type : java.util.List.of(MySessionApplicationCreateRequest.class, MySessionApplicationUpdateRequest.class)) {
            for (int count : new int[]{3, 4}) {
                String careers = String.join(",", java.util.Collections.nCopies(count, "{\"name\":\"band\",\"period\":\"2026\"}"));
                String links = String.join(",", java.util.Collections.nCopies(count, "{\"url\":\"https://example.com/video\"}"));
                String json = """
                        {"title":"title","purpose":"purpose","oneLineIntro":"intro","intro":"intro",
                        "part":"DRUM","skillLevel":"BEGINNER","genre":"INDIE","region":"SEOUL",
                        "availableActivities":["REGULAR_REHEARSAL"],"careers":[%s],"portfolioLinks":[%s]}
                        """.formatted(careers, links);
                Object request = mapper.readValue(json, type);
                var violations = validator.validate(request);
                if (count == 3) assertThat(violations).isEmpty();
                else assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                        .contains("careers", "portfolioLinks");
            }
        }
    }

    private final Validator validator =
            Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void applicationTextLengthsMatchPolicy() {
        assertApplicationLengths(MySessionApplicationCreateRequest.class);
        assertApplicationLengths(MySessionApplicationUpdateRequest.class);
    }

    @Test
    void careerTextLengthsMatchPolicy() {
        assertCareerLengths(MySessionApplicationCreateRequest.CareerRequest.class);
        assertCareerLengths(MySessionApplicationUpdateRequest.CareerRequest.class);
    }

    private void assertApplicationLengths(Class<?> type) {
        assertThat(maxSize(type, "title")).isEqualTo(50);
        assertThat(maxSize(type, "purpose")).isEqualTo(50);
        assertThat(maxSize(type, "oneLineIntro")).isEqualTo(50);
        assertThat(maxSize(type, "intro")).isEqualTo(500);
    }

    private void assertCareerLengths(Class<?> type) {
        assertThat(maxSize(type, "name")).isEqualTo(50);
        assertThat(maxSize(type, "period")).isEqualTo(50);
        assertThat(maxSize(type, "description")).isEqualTo(50);
    }

    private int maxSize(Class<?> type, String property) {
        BeanDescriptor descriptor = validator.getConstraintsForClass(type);
        return descriptor.getConstraintsForProperty(property).getConstraintDescriptors().stream()
                .filter(constraint -> constraint.getAnnotation()
                        .annotationType().getName()
                        .equals("jakarta.validation.constraints.Size"))
                .map(constraint -> (Integer) constraint.getAttributes().get("max"))
                .findFirst()
                .orElseThrow();
    }
}
