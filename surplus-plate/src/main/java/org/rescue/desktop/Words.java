package org.rescue.desktop;

import java.text.MessageFormat;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.Pattern;
import org.rescue.platform.RescueService.Notification;

final class Words {
    static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    static final Map<String,String> LANGUAGES = Collections.unmodifiableMap(new LinkedHashMap<>(Map.of(
            "en","English", "kn","ಕನ್ನಡ", "hi","हिन्दी")));
    private static final Pattern REFERENCE = Pattern.compile("#([0-9]+)");
    private static final Map<String,Words> cached = new HashMap<>();
    static { LANGUAGES.keySet().forEach(tag -> cached.put(tag,new Words(tag))); }
    static Words forLanguage(String tag) { return cached.getOrDefault(tag,cached.get("en")); }
    final Locale locale;
    private final DateTimeFormatter dates;
    private final java.text.NumberFormat numbers;
    private final ResourceBundle bundle;
    Words(String tag) {
        locale = Locale.forLanguageTag(LANGUAGES.containsKey(tag) ? tag : "en");
        dates = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT).withLocale(locale).withZone(ZONE);
        numbers = java.text.NumberFormat.getNumberInstance(locale);
        numbers.setMaximumFractionDigits(1);
        bundle = ResourceBundle.getBundle("desktop.words",locale);
    }
    String t(String key, Object... args) {
        String value = bundle.containsKey(key) ? bundle.getString(key) : key;
        return args.length==0 ? value : new MessageFormat(value,locale).format(args);
    }
    String date(Instant instant) {
        return dates.format(instant);
    }
    String number(Number n) { return numbers.format(n); }
    String alert(Notification note) {
        String message=note.message();
        String event=note.type();
        if (event.equals("NEW_FOOD")) return t(event, message.substring(message.indexOf(": ")+2));
        if (event.equals("ACCOUNT_REVIEW")) return t(event, t(message.endsWith("VERIFIED")?"VERIFIED":"REJECTED"));
        var match=REFERENCE.matcher(message);
        return bundle.containsKey("event."+event) ? t("event."+event,match.find()?match.group(1):"") : t("alerts");
    }
}
