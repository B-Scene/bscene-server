package com.umc.bscene.global.config;

import com.umc.bscene.domain.band.response.code.BandErrorCode;
import com.umc.bscene.global.response.ErrorResponse;
import com.umc.bscene.global.swagger.SwaggerErrorExamples;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BandPermissionsDocumentationTest {
    @Test
    void bandErrorCodesAreUniqueAndNamedSwaggerExamplesKeepTheirMeaning() {
        assertThat(BandErrorCode.values()).extracting(BandErrorCode::getCode).doesNotHaveDuplicates();
        var media = new MediaType()
                .addExamples("invite", new Example().$ref("#/components/examples/BAND_MEMBER_INVITE_FORBIDDEN"))
                .addExamples("profile", new Example().$ref("#/components/examples/PROFILE_ACTIVATION_FORBIDDEN"));
        var operation = new Operation().responses(new ApiResponses().addApiResponse("403",
                new ApiResponse().content(new Content().addMediaType("application/json", media))));
        var document = new OpenAPI().components(new Components()).paths(new Paths()
                .addPathItem("/test", new PathItem().get(operation)));
        SwaggerErrorExamples.register(document);

        var examples = document.getComponents().getExamples();
        assertThat(((ErrorResponse) examples.get("PROFILE_ACTIVATION_FORBIDDEN").getValue()).getCode())
                .isEqualTo("PROFILE403_1");
        assertThat(((ErrorResponse) examples.get("BAND_MEMBER_INVITE_FORBIDDEN").getValue()).getCode())
                .isEqualTo("MEMBER403_2");
    }

    @Test
    void permissionTableDistinguishesActiveMemberDecisionsAndOwnerCheckedMarker() {
        String description = new SwaggerOpenApiConfig().bsceneOpenApi("").getInfo().getDescription();
        assertThat(description).contains("활성 MEMBER 프로필", "세션 지원 수락·거절", "확인 표시는 오너만");
    }
}
