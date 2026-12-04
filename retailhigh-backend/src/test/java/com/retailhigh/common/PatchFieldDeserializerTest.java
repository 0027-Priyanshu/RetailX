package com.retailhigh.common;

import com.retailhigh.config.JacksonConfig;
import com.retailhigh.dto.UpdateUserRequest;
import com.retailhigh.entity.UserRole;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PatchFieldDeserializerTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .addModule(new JacksonConfig().patchFieldJacksonModule())
            .build();

    @Test
    void distinguishesOmittedExplicitNullAndValueOnRecord() {
        UUID storeId = UUID.fromString("01938a4f-1c20-7000-8000-00000000012a");

        UpdateUserRequest omittedOnly = mapper.readValue("{}", UpdateUserRequest.class);
        assertThat(omittedOnly.hasAnyField()).isFalse();
        assertThat(omittedOnly.fullName()).isInstanceOf(PatchField.Omitted.class);
        assertThat(omittedOnly.role()).isInstanceOf(PatchField.Omitted.class);
        assertThat(omittedOnly.storeId()).isInstanceOf(PatchField.Omitted.class);
        assertThat(omittedOnly.isActive()).isInstanceOf(PatchField.Omitted.class);

        UpdateUserRequest explicitNullStore = mapper.readValue(
                "{\"role\":\"ADMIN\",\"store_id\":null,\"is_active\":false}",
                UpdateUserRequest.class
        );
        assertThat(explicitNullStore.hasAnyField()).isTrue();
        assertThat(explicitNullStore.fullName()).isInstanceOf(PatchField.Omitted.class);
        assertThat(explicitNullStore.role()).isEqualTo(PatchField.of(UserRole.ADMIN));
        assertThat(explicitNullStore.storeId()).isInstanceOf(PatchField.Null.class);
        assertThat(explicitNullStore.isActive()).isEqualTo(PatchField.of(false));

        UpdateUserRequest withStore = mapper.readValue(
                "{\"full_name\":\"Store Manager\",\"store_id\":\"" + storeId + "\"}",
                UpdateUserRequest.class
        );
        assertThat(withStore.fullName()).isEqualTo(PatchField.of("Store Manager"));
        assertThat(withStore.storeId()).isEqualTo(PatchField.of(storeId));
        assertThat(withStore.role()).isInstanceOf(PatchField.Omitted.class);
        assertThat(withStore.isActive()).isInstanceOf(PatchField.Omitted.class);
    }
}
