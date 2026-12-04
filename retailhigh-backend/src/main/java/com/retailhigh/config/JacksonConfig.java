package com.retailhigh.config;

import com.retailhigh.common.PatchField;
import com.retailhigh.common.PatchFieldDeserializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.module.SimpleModule;

@Configuration
public class JacksonConfig {

    @Bean
    @SuppressWarnings({"unchecked", "rawtypes"})
    public JacksonModule patchFieldJacksonModule() {
        SimpleModule module = new SimpleModule("retailhigh-patch-field");
        module.addDeserializer((Class) PatchField.class, new PatchFieldDeserializer());
        return module;
    }
}
