package com.trazo.game;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.*;

/** A single authoritative game loop. All state changes are serialized by its monitor. */
@Component
public class GameServer extends TextWebSocketHandler {
    private static final long GRACE=30_000;
    private final ObjectMapper json;
    private final Store store;
    private final SecureRandom random=new SecureRandom();
    private final Map<String,Room> rooms=new LinkedHashMap<>();
    private final Map<String,Player> tokens=new HashMap<>();
    private final Map<String,Player> connections=new HashMap<>();
    private final Set<WebSocketSession> sockets=new HashSet<>();
    private Map<String,Map<String,String>> words;
    public GameServer(ObjectMapper json, Store store){this.json=json;this.store=store;}
    @PostConstruct public void init() throws IOException {
        try(var in=new ClassPathResource("static/words.json").getInputStream()){
            words=json.readValue(in,new TypeReference<>(){});
        }
        store.recover();
    }
    static class Player {
        final UUID id; final String token;
        final String name,avatar; WebSocketSession socket; Room room; int points; boolean ready,modelReady;
        long disconnected, lastMessage, window; int messages;
        Player(String name,String avatar){this(UUID.randomUUID(),UUID.randomUUID().toString()+UUID.randomUUID(),name,avatar);}
        Player(UUID id,String token,String name,String avatar){this.id=id;this.token=token;this.name=name;this.avatar=avatar;}
    }
    static class Drawing {
        final Player player; final String word,translation; final List<Map<String,Object>> events=new ArrayList<>();
        int points,segments; Long hit; long lastGuess; boolean done;
        Drawing(Player p,String word,String translation){this.player=p;this.word=word;this.translation=translation;}
    }
    static class Room {
        final UUID id=UUID.randomUUID(); final String code,name,difficulty; final boolean publicRoom;
        final int seconds,totalRounds,maxPlayers; final List<Player> players=new ArrayList<>();
        final Map<UUID,Drawing> drawings=new LinkedHashMap<>(); final Set<String> used=new HashSet<>();
        Player host; String phase="LOBBY"; int round; UUID roundId; long start,deadline,replayStart,replayEnd,emptySince;
        List<Map<String,Object>> clips=List.of();
        Room(String code,String name,boolean publicRoom,String difficulty,int seconds,int totalRounds,int maxPlayers){
            this.code=code;this.name=name;this.publicRoom=publicRoom;this.difficulty=difficulty;this.seconds=seconds;this.totalRounds=totalRounds;this.maxPlayers=maxPlayers;
        }
    }
    static Map<String,Object> data(Object... pairs){var map=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)map.put((String)pairs[i],pairs[i+1]);return map;}
    private void send(WebSocketSession s,Map<String,Object> m){
        if(s==null||!s.isOpen())return;
        try{s.sendMessage(new TextMessage(json.writeValueAsString(m)));}catch(IOException|IllegalStateException e){try{s.close();}catch(Exception ignored){}}
    }
    private void send(Player p,Map<String,Object> m){send(p.socket,m);}
    private void error(WebSocketSession s,String msg){send(s,data("type","error","message",msg));}
    private static String text(JsonNode n,String key,int max){String s=n.path(key).asText("").strip();if(s.length()>max)throw new IllegalArgumentException("Texto demasiado largo.");return s;}
    private static void require(boolean valid,String message){if(!valid)throw new IllegalArgumentException(message);}
    @Override public synchronized void afterConnectionEstablished(WebSocketSession s) throws Exception {
        if(sockets.size()>=200){s.close(CloseStatus.POLICY_VIOLATION);return;}
        sockets.add(s);send(s,data("type","hello","now",System.currentTimeMillis()));
    }
    @Override public synchronized void afterConnectionClosed(WebSocketSession s,CloseStatus status){
        sockets.remove(s);Player p=connections.remove(s.getId());if(p==null||p.socket!=s)return;
        p.socket=null;p.disconnected=System.currentTimeMillis();if(p.room!=null)broadcast(p.room);
    }
    @Override protected synchronized void handleTextMessage(WebSocketSession s,TextMessage message){
        try{
            JsonNode n=json.readTree(message.getPayload());String type=text(n,"type",24);
            Player p=connections.get(s.getId());long now=System.currentTimeMillis();
            if(type.equals("hello")){if(p==null)hello(s,n);return;}
            require(p!=null,"Primero elige tu nombre.");
            if(now-p.window>=1000){p.window=now;p.messages=0;}require(++p.messages<=45,"Demasiados mensajes.");
            if(type.equals("ping")){send(p,data("type","pong","now",now,"sent",n.path("sent").asLong()));return;}
            switch(type){
                case "list" -> list(p);
                case "history" -> send(p,data("type","history","items",store.history(p.id)));
                case "create" -> create(p,n);
                case "join" -> join(p,text(n,"code",6).toUpperCase(Locale.ROOT));
                case "leave" -> leave(p);
                case "model" -> {p.modelReady=n.path("ready").asBoolean();if(p.room!=null && p.room.phase.equals("LOBBY"))broadcast(p.room);}
                case "ready" -> {Room r=room(p,"LOBBY");p.ready=n.path("ready").asBoolean();broadcast(r);}
                case "start" -> {Room r=room(p,"LOBBY");require(r.host==p,"Solo el anfitrión puede empezar.");require(r.players.stream().allMatch(x->x.socket!=null&&x.modelReady&&(x==p||x.ready)),"Todos deben estar listos y tener la IA cargada.");next(r,now);}
                case "ink" -> ink(p,n,now);
                case "guess" -> guess(p,n,now);
                case "continue" -> {Room r=room(p,"SCORES");p.ready=true;broadcast(r);advanceIfReady(r,now);}
                default -> throw new IllegalArgumentException("Acción desconocida.");
            }
        }catch(IllegalArgumentException e){error(s,e.getMessage());}catch(Exception e){System.err.println("Trazo: "+e);error(s,"No se pudo completar la acción. Inténtalo otra vez.");}
    }
    private void hello(WebSocketSession s,JsonNode n){
        String token=text(n,"token",100);Player p=tokens.get(token);
        if(p==null && token.length()==72){p=store.findPlayer(token);if(p!=null)tokens.put(p.token,p);}
        if(p==null){
            String name=text(n,"name",24);require(!name.isBlank(),"Escribe tu nombre.");require(tokens.size()<5000,"Servidor lleno.");
            String avatar=text(n,"avatar",12);if(!List.of("🐸","🐱","🦊","🐼","🐙","👻","🐥","🐵").contains(avatar))avatar="🐸";
            p=new Player(name,avatar);store.player(p);tokens.put(p.token,p);
        }
        if(p.socket!=null&&p.socket!=s){connections.remove(p.socket.getId());try{p.socket.close();}catch(IOException ignored){}}
        p.socket=s;p.disconnected=0;p.modelReady=false;connections.put(s.getId(),p);
        send(p,data("type","identity","id",p.id,"token",p.token,"name",p.name,"avatar",p.avatar));
        if(p.room!=null){broadcast(p.room);Drawing d=p.room.drawings.get(p.id);if(p.room.phase.equals("DRAW")&&d!=null)send(p,data("type","restore","roundId",p.room.roundId,"events",d.events));}else list(p);
    }
    private Room room(Player p,String phase){require(p.room!=null,"No estás en una sala.");require(p.room.phase.equals(phase),"Esta acción no está disponible ahora.");return p.room;}
    private void create(Player p,JsonNode n){
        require(p.room==null,"Sal de tu partida primero.");require(rooms.size()<50,"Hay demasiadas salas activas.");
        String name=text(n,"name",40),difficulty=text(n,"difficulty",12);require(words.containsKey(difficulty),"Dificultad inválida.");
        int seconds=n.path("seconds").asInt(),rounds=n.path("rounds").asInt(),max=n.path("maxPlayers").asInt();
        require(List.of(15,20,30,45,60).contains(seconds)&&rounds>=1&&rounds<=10&&max>=2&&max<=8,"Configuración inválida.");
        String code;do{code="";for(int i=0;i<6;i++)code+="ABCDEFGHJKLMNPQRSTUVWXYZ23456789".charAt(random.nextInt(32));}while(rooms.containsKey(code));
        Room r=new Room(code,name.isBlank()?"Sala de "+p.name:name,n.path("public").asBoolean(),difficulty,seconds,rounds,max);r.host=p;
        store.create(r,p);rooms.put(code,r);attach(r,p);broadcast(r);refreshLists();
    }
    private void join(Player p,String code){
        require(p.room==null,"Sal de tu partida primero.");Room r=rooms.get(code);require(r!=null,"No existe esa sala.");
        require(r.phase.equals("LOBBY"),"La partida ya ha empezado.");require(r.players.size()<r.maxPlayers,"Sala llena.");
        store.join(r,p);attach(r,p);broadcast(r);refreshLists();
    }
    private void attach(Room r,Player p){p.room=r;p.points=0;p.ready=false;r.players.add(p);}
    private void list(Player p){send(p,data("type","rooms","rooms",rooms.values().stream().filter(r->r.publicRoom&&r.phase.equals("LOBBY")&&r.players.size()<r.maxPlayers).map(r->data("code",r.code,"name",r.name,"difficulty",r.difficulty,"seconds",r.seconds,"rounds",r.totalRounds,"count",r.players.size(),"max",r.maxPlayers)).toList()));}
    private void refreshLists(){for(Player p:connections.values())if(p.room==null)list(p);}
    private void leave(Player p){
        Room r=p.room;if(r==null){list(p);return;}p.room=null;p.ready=false;r.players.remove(p);
        if(r.host==p)r.host=r.players.isEmpty()?null:r.players.getFirst();
        Drawing d=r.drawings.get(p.id);if(d!=null)d.done=true;
        if(r.players.isEmpty()){if(!r.phase.equals("FINAL")){r.phase="ABANDONADA";store.phase(r);}rooms.remove(r.code);}
        else{broadcast(r);if(r.phase.equals("SCORES"))advanceIfReady(r,System.currentTimeMillis());}
        send(p,data("type","left"));refreshLists();
    }
    private void next(Room r,long now){
        r.phase="DRAW";r.round++;r.roundId=UUID.randomUUID();r.start=now+2500;r.deadline=r.start+r.seconds*1000L;r.drawings.clear();r.clips=List.of();
        var choices=new ArrayList<>(words.get(r.difficulty).keySet());choices.removeAll(r.used);
        if(choices.isEmpty()){r.used.clear();choices.addAll(words.get(r.difficulty).keySet());}
        String target=choices.get(random.nextInt(choices.size()));r.used.add(target);
        // Same word for everyone: identical difficulty and fair time comparison.
        for(Player p:r.players){p.ready=false;r.drawings.put(p.id,new Drawing(p,target,words.get(r.difficulty).get(target)));}
        store.phase(r);broadcast(r);refreshLists();
    }
    private Drawing active(Player p,JsonNode n,long now){
        Room r=p.room;if(r==null||!r.phase.equals("DRAW")||!r.roundId.toString().equals(n.path("roundId").asText())||now<r.start||now>=r.deadline)return null;
        Drawing d=r.drawings.get(p.id);return d==null||d.done?null:d;
    }
    private void ink(Player p,JsonNode n,long now){
        Drawing d=active(p,n,now);if(d==null)return;JsonNode arr=n.path("events");require(arr.isArray()&&arr.size()<=80,"Demasiados trazos.");
        long elapsed=now-p.room.start;
        for(JsonNode e:arr){if(d.events.size()>=16000)break;String kind=e.path("kind").asText();
            if(kind.equals("clear")){d.events.add(data("kind","clear","t",elapsed));d.segments=0;continue;}
            if(!kind.equals("line"))continue;
            int x=e.path("x").asInt(-1),y=e.path("y").asInt(-1),x2=e.path("x2").asInt(-1),y2=e.path("y2").asInt(-1);
            if(Math.min(Math.min(x,y),Math.min(x2,y2))<0||Math.max(Math.max(x,y),Math.max(x2,y2))>1000)continue;
            int width=Rules.bound(e.path("width").asInt(12),5,80);boolean erase=e.path("erase").asBoolean();
            d.events.add(data("kind","line","t",elapsed,"x",x,"y",y,"x2",x2,"y2",y2,"width",width,"erase",erase));if(!erase)d.segments++;
        }
    }
    private void guess(Player p,JsonNode n,long now){
        Drawing d=active(p,n,now);if(d==null||d.segments<2||now-d.lastGuess<350)return;d.lastGuess=now;
        String label=Rules.normalize(text(n,"label",80));double confidence=n.path("confidence").asDouble(-1);if(label.isBlank()||!Double.isFinite(confidence)||confidence<0||confidence>1)return;
        long elapsed=now-p.room.start;boolean hit=Rules.correct(d.word,label,confidence);String translated=words.values().stream().map(m->m.get(label)).filter(Objects::nonNull).findFirst().orElse(label);
        d.events.add(data("kind","guess","t",elapsed,"label",translated,"confidence",confidence,"hit",hit));
        if(hit){d.hit=elapsed;d.points=Rules.points(elapsed,p.room.seconds*1000L);d.done=true;}
        send(p,data("type","guess","roundId",p.room.roundId,"label",translated,"confidence",confidence,"hit",hit,"points",d.points));
        if(hit)broadcast(p.room);
    }
    private void finishRound(Room r,long now){
        long end=Math.min(now,r.deadline);store.round(r,end);
        r.phase="REPLAY";r.replayStart=now+800;long cursor=0;var clips=new ArrayList<Map<String,Object>>();
        for(Drawing d:r.drawings.values()){
            d.done=true;if(d.player.room==r)d.player.points+=d.points;
            long last=d.events.isEmpty()?0:((Number)d.events.getLast().get("t")).longValue();long length=Math.max(2300,Math.min(17_000,last/4+1600));
            clips.add(data("id",d.player.id,"name",d.player.name,"avatar",d.player.avatar,"word",d.translation,"points",d.points,"hit",d.hit,"events",d.events,"offset",cursor,"duration",length));cursor+=length;
        }
        r.clips=clips;r.replayEnd=r.replayStart+cursor;broadcast(r);
    }
    private void advanceIfReady(Room r,long now){
        if(!r.phase.equals("SCORES")||r.players.isEmpty()||!r.players.stream().allMatch(p->p.ready))return;
        if(r.round>=r.totalRounds){r.phase="FINAL";store.phase(r);broadcast(r);}else next(r,now);
    }
    private void broadcast(Room r){
        long now=System.currentTimeMillis();var members=r.players.stream().sorted(Comparator.comparingInt((Player p)->p.points).reversed()).map(p->data("id",p.id,"name",p.name,"avatar",p.avatar,"points",p.points,"ready",p.ready,"modelReady",p.modelReady,"connected",p.socket!=null,"host",p==r.host,"done",r.drawings.containsKey(p.id)&&r.drawings.get(p.id).done)).toList();
        for(Player p:r.players){
            var m=data("type","state","now",now,"phase",r.phase,"code",r.code,"name",r.name,"public",r.publicRoom,"difficulty",r.difficulty,"seconds",r.seconds,"totalRounds",r.totalRounds,"round",r.round,"roundId",r.roundId,"start",r.start,"deadline",r.deadline,"players",members,"host",p==r.host);
            Drawing d=r.drawings.get(p.id);
            if(r.phase.equals("DRAW")&&d!=null){m.put("word",d.translation);m.put("done",d.done);m.put("earned",d.points);}
            if(r.phase.equals("REPLAY")){m.put("clips",r.clips);m.put("replayStart",r.replayStart);m.put("replayEnd",r.replayEnd);}
            if(r.phase.equals("SCORES")||r.phase.equals("FINAL"))m.put("roundScores",r.drawings.values().stream().map(x->data("id",x.player.id,"points",x.points,"hit",x.hit,"word",x.translation)).toList());
            send(p,m);
        }
    }
    @Scheduled(fixedDelay=200) public synchronized void tick(){
        long now=System.currentTimeMillis();
        for(Player p:new ArrayList<>(tokens.values()))if(p.socket==null&&p.disconnected>0&&now-p.disconnected>GRACE&&p.room!=null)leave(p);
        for(Room r:new ArrayList<>(rooms.values()))try{
            if(r.phase.equals("DRAW")&&now>=r.start&&(now>=r.deadline||r.drawings.values().stream().allMatch(d->d.done)))finishRound(r,now);
            if(r.phase.equals("REPLAY")&&now>=r.replayEnd){r.phase="SCORES";r.players.forEach(p->p.ready=false);store.phase(r);broadcast(r);}
        }catch(Exception e){System.err.println("Error de ronda: "+e);for(Player p:r.players)error(p.socket,"No se pudo guardar la ronda. Reintentando…");}
        tokens.values().removeIf(p->p.socket==null&&p.room==null&&p.disconnected>0&&now-p.disconnected>86_400_000L);
    }
}
