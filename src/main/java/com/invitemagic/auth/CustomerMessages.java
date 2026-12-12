package com.invitemagic.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Configuration(proxyBeanMethods = false)
public class CustomerMessages {
    private static final Locale HINDI = Locale.forLanguageTag("hi");
    private static final ResourceBundle ENGLISH = bundle(Locale.ENGLISH);
    private static final ResourceBundle HINDI_MESSAGES = bundle(HINDI);
    private static final Map<String, String> KEYS = ENGLISH.keySet().stream()
            .filter(key -> key.startsWith("error."))
            .collect(Collectors.toUnmodifiableMap(ENGLISH::getString, key -> key));
    private static final List<NumberedMessage> NUMBERED = KEYS.entrySet().stream()
            .filter(entry -> entry.getKey().contains("{0}"))
            .map(entry -> {
                String[] parts = entry.getKey().split(Pattern.quote("{0}"), -1);
                return new NumberedMessage(Pattern.compile(Pattern.quote(parts[0]) + "(\\d+)" + Pattern.quote(parts[1])),
                        entry.getValue());
            }).toList();

    private record NumberedMessage(Pattern pattern, String key) {}

    @Bean
    AcceptHeaderLocaleResolver localeResolver() {
        return resolver();
    }

    private static AcceptHeaderLocaleResolver resolver() {
        var resolver = new AcceptHeaderLocaleResolver();
        resolver.setSupportedLocales(List.of(Locale.ENGLISH, HINDI));
        resolver.setDefaultLocale(Locale.ENGLISH);
        return resolver;
    }

    private static final AcceptHeaderLocaleResolver FILTER_LOCALES = resolver();

    public static Locale locale(HttpServletRequest request) {
        return FILTER_LOCALES.resolveLocale(request);
    }

    public static String detail(String english) {
        return detail(english, LocaleContextHolder.getLocale());
    }

    public static String billingPlan(String code,String field) {
        var messages=HINDI.getLanguage().equals(LocaleContextHolder.getLocale().getLanguage())?HINDI_MESSAGES:ENGLISH;
        return messages.getString("billing.plan."+code+"."+field);
    }

    public static String detail(String english, Locale locale) {
        if (!HINDI.getLanguage().equals(locale.getLanguage()) || english == null) return english;
        String key = KEYS.get(english);
        if (key != null) return HINDI_MESSAGES.getString(key);
        String scenePrefix="Scene text is too long: ";
        if(english.startsWith(scenePrefix)) {
            String scene=english.substring(scenePrefix.length());
            if(scene.matches("[a-z][a-z0-9-]{0,55}"))
                return HINDI_MESSAGES.getString("error.studio.sceneOverflow").replace("{0}",scene);
        }
        String fieldPrefix="Invalid studio field: ";
        if(english.startsWith(fieldPrefix)) {
            String field=english.substring(fieldPrefix.length());
            if(field.matches("[a-zA-Z0-9.\\[\\]]{1,64}"))
                return HINDI_MESSAGES.getString("error.studio.invalidField").replace("{0}",field);
        }
        for (NumberedMessage message : NUMBERED) {
            var matcher = message.pattern().matcher(english);
            if (matcher.matches()) return HINDI_MESSAGES.getString(message.key()).replace("{0}", matcher.group(1));
        }
        return HINDI_MESSAGES.getString("error.generic");
    }

    private static ResourceBundle bundle(Locale locale) {
        return ResourceBundle.getBundle("messages", locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
}
