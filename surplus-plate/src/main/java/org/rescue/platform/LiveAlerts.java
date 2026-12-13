package org.rescue.platform;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class LiveAlerts {
    public record Change(Long accountId) {
        static Change newFood() { return new Change(null); }
    }
    private record Listener(long accountId, boolean recipient, SseEmitter stream) {}
    private final Set<Listener> listeners=ConcurrentHashMap.newKeySet();

    public SseEmitter subscribe(AccountService.Account account) throws IOException {
        var stream=new SseEmitter(60000L);
        var listener=new Listener(account.id(),account.is("NGO") && account.verified(),stream);
        listeners.add(listener);
        stream.onCompletion(()->listeners.remove(listener));
        stream.onTimeout(()->{listeners.remove(listener);stream.complete();});
        stream.onError(e->listeners.remove(listener));
        try { stream.send(SseEmitter.event().comment("connected")); }
        catch(IOException e) {listeners.remove(listener);throw e;}
        return stream;
    }

    @TransactionalEventListener
    public void committed(Change change) {
        for(var listener:listeners) {
            if(change.accountId()==null ? !listener.recipient() : change.accountId()!=listener.accountId()) continue;
            try {listener.stream().send(SseEmitter.event().data("refresh"));}
            catch(IOException | IllegalStateException e){listeners.remove(listener);}
        }
    }
}
