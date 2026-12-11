package org.tvbox.panadonikproxy;
import java.util.*;

/** In-memory validated routes only. All timestamps use monotonic elapsed milliseconds. */
final class ProxyPool {
    static final long TTL=300000, COOLDOWN=120000;
    private static final class Entry {
        final Gateway.Upstream proxy; final long until, latency; final int successes; final double mbps;
        Entry(Gateway.Upstream p,long now,long ms,int ok,double speed){proxy=p;until=now+TTL;latency=ms;successes=ok;mbps=speed;}
        long score(){return proxy.protocol.equals("dpi") ? Long.MAX_VALUE - latency
                : successes*1000L+(long)(Math.min(25,mbps)*100)-latency
                -(proxy.protocol.equals("http")||proxy.protocol.equals("https")?100:0);}
    }
    private final Map<String,Entry> good=new HashMap<>();
    private final Map<String,Long> blocked=new HashMap<>();
    private Gateway.Upstream active;
    synchronized void offer(Gateway.Upstream p,long now,long latency,double mbps){
        if(blocked.getOrDefault(p.toString(),0L)>now)return;
        Entry old=good.get(p.toString());
        good.put(p.toString(),new Entry(p,now,latency,old==null?1:Math.min(20,old.successes+1),mbps));
    }
    synchronized void clear() {
        good.clear();
        blocked.clear();
        active = null;
    }
    synchronized Gateway.Upstream current(){return active;}
    /** ByeDPI is the primary route: a validated dpi entry outranks any healthy proxy entry. */
    synchronized boolean hasDpi(long now){
        for(Entry e:good.values())
            if(e.until>now && e.proxy.protocol.equals("dpi")) return true;
        return false;
    }
    private Entry bestDpi(long now){
        Entry best=null;
        for(Entry e:good.values())
            if(e.until>now && e.proxy.protocol.equals("dpi") && (best==null||e.score()>best.score())) best=e;
        return best;
    }
    synchronized Gateway.Upstream choose(long now){
        good.values().removeIf(e->e.until<=now);
        blocked.values().removeIf(t->t<=now);
        Entry current=active==null?null:good.get(active.toString());
        if(current!=null){
            if(!current.proxy.protocol.equals("dpi")){
                Entry dpi=bestDpi(now);
                if(dpi!=null){active=dpi.proxy;return active;}
            }
            active=current.proxy;return active;
        }
        active=null;
        Entry best=null;
        for(Entry e:good.values())
            if(best==null||e.score()>best.score())best=e;
        if(best!=null)active=best.proxy;
        return active;
    }
    synchronized Gateway.Upstream fail(Gateway.Upstream p,long now){
        if(p==null)return choose(now);
        good.remove(p.toString());blocked.put(p.toString(),now+COOLDOWN);
        if(active!=null&&active.toString().equals(p.toString()))active=null;
        return choose(now);
    }
    synchronized int size(long now){good.values().removeIf(e->e.until<=now);return good.size();}
    synchronized boolean contains(Gateway.Upstream route,long now){
        Entry entry=good.get(route.toString());
        if(entry==null)return false;
        if(entry.until<=now){good.remove(route.toString());return false;}
        return entry.proxy==route;
    }
    synchronized List<Gateway.Upstream> candidates(long now){
        size(now);List<Gateway.Upstream> r=new ArrayList<>();
        for(Entry e:good.values())r.add(e.proxy);return r;
    }
}
