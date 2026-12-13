package org.rescue.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The browser can switch every supported language from a single cacheable startup resource. */
@RestController
public class BrowserLanguages {
    private final String script;
    private final String version;
    public BrowserLanguages(ObjectMapper json) throws IOException {
        var languages = List.of("en","kn","hi");
        var messages = new LinkedHashMap<String,Map<String,String>>();
        for(String tag : languages) {
            Locale locale=Locale.forLanguageTag(tag);
            Map<String,String> entries=new HashMap<>();
            addBundle(entries,"messages",locale);
            addBundle(entries,"desktop.words",locale);
            messages.put(tag,entries);
        }
        try(var input=new ClassPathResource("browser-messages.json").getInputStream()) {
            Map<String,List<String>> copy=json.readValue(input,new TypeReference<>() {});
            copy.forEach((english,translations)->{
                messages.get("en").put(english,english);
                for(int i=1;i<languages.size();i++) {
                    String translated=i<=translations.size()?translations.get(i-1):english;
                    messages.get(languages.get(i)).put(english,translated==null || translated.isBlank()?english:translated);
                }
            });
        } catch(java.io.FileNotFoundException missing) {
            // Supplemental entries use their English source text as keys.
            org.slf4j.LoggerFactory.getLogger(BrowserLanguages.class).warn("Browser translations missing; using English for supplemental labels");
        }
        String catalog=json.writeValueAsString(messages).replace("<","\\u003c").replace(">","\\u003e").replace("&","\\u0026");
        version=Integer.toHexString(catalog.hashCode());
        script="window.surplusCatalog="+catalog+";window.surplusCatalogVersion='"+version+"';";
    }
    private void addBundle(Map<String,String> entries,String base,Locale locale) {
        var english=ResourceBundle.getBundle(base,Locale.ROOT);
        var translated=ResourceBundle.getBundle(base,locale,ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
        for(String key:english.keySet()) {
            String value=translated.getString(key);
            entries.put(key,value);
            entries.putIfAbsent(english.getString(key),value);
        }
    }
    @GetMapping(value="/js/surplus-languages.js",produces="application/javascript;charset=UTF-8")
    public ResponseEntity<String> languages() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).eTag(version).body(script);
    }
}
