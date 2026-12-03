package com.trazo.game;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GameServerTest {
    private final ObjectMapper json=new ObjectMapper();
    private Store store; private GameServer game;
    class Client {
        final WebSocketSession socket=mock(WebSocketSession.class);
        final List<JsonNode> messages=new ArrayList<>();
        Client(String name) throws Exception {
            when(socket.getId()).thenReturn(UUID.randomUUID().toString());when(socket.isOpen()).thenReturn(true);
            doAnswer(i->{messages.add(json.readTree(((TextMessage)i.getArgument(0)).getPayload()));return null;}).when(socket).sendMessage(any());
            game.afterConnectionEstablished(socket);send("type","hello","name",name,"avatar","🐸");
        }
        void send(Object... fields) throws Exception {game.handleTextMessage(socket,new TextMessage(json.writeValueAsString(GameServer.data(fields))));}
        JsonNode last(String type){return messages.stream().filter(m->m.path("type").asText().equals(type)).reduce((a,b)->b).orElseThrow();}
        void model() throws Exception{send("type","model","ready",true);}
    }
    @BeforeEach void setup() throws Exception {store=mock(Store.class);game=new GameServer(json,store);game.init();}
    private String create(Client a,boolean visible) throws Exception {a.send("type","create","name","Artistas","public",visible,"difficulty","easy","seconds",15,"rounds",1,"maxPlayers",2);return a.last("state").path("code").asText();}
    @SuppressWarnings("unchecked") private GameServer.Room room(String code) throws Exception {var f=GameServer.class.getDeclaredField("rooms");f.setAccessible(true);return ((Map<String,GameServer.Room>)f.get(game)).get(code);}
    @Test void privateRoomIsNotListedButCodeWorks() throws Exception {var a=new Client("Ana");var b=new Client("Luis");String code=create(a,false);b.send("type","list");assertEquals(0,b.last("rooms").path("rooms").size());b.send("type","join","code",code);assertEquals(2,b.last("state").path("players").size());}
    @Test void publicRoomIsListed() throws Exception {var a=new Client("Ana");var b=new Client("Luis");String code=create(a,true);assertEquals(code,b.last("rooms").path("rooms").get(0).path("code").asText());}
    @Test void nonHostCannotStart() throws Exception {var a=new Client("Ana");var b=new Client("Luis");String code=create(a,true);b.send("type","join","code",code);b.send("type","start");assertTrue(b.last("error").path("message").asText().contains("anfitrión"));}
    @Test void needsModelAndReady() throws Exception {var a=new Client("Ana");create(a,true);a.send("type","start");assertTrue(a.last("error").path("message").asText().contains("listos"));}
    @Test void completeRoundReplayScoresAndContinue() throws Exception {
        var a=new Client("Ana");var b=new Client("Luis");String code=create(a,true);b.send("type","join","code",code);a.model();b.model();b.send("type","ready","ready",true);a.send("type","start");
        var r=room(code);assertEquals("DRAW",r.phase);assertEquals(a.last("state").path("word"),b.last("state").path("word"));r.start=System.currentTimeMillis()-1000;r.deadline=r.start+15000;
        String id=r.roundId.toString();var line=GameServer.data("kind","line","x",10,"y",10,"x2",500,"y2",500,"width",14,"erase",false);
        a.send("type","ink","roundId",id,"events",List.of(line,line));b.send("type","ink","roundId",id,"events",List.of(line,line));
        String word=r.drawings.values().iterator().next().word;a.send("type","guess","roundId",id,"label",word,"confidence",.99);b.send("type","guess","roundId",id,"label",word,"confidence",.99);
        assertTrue(a.last("guess").path("hit").asBoolean());game.tick();assertEquals("REPLAY",r.phase);assertEquals(2,a.last("state").path("clips").size());verify(store,times(1)).round(eq(r),anyLong());
        r.replayEnd=0;game.tick();assertEquals("SCORES",r.phase);a.send("type","continue");assertEquals("SCORES",r.phase);b.send("type","continue");assertEquals("FINAL",r.phase);
    }
    @Test void guessedWithoutDrawingDoesNotScore() throws Exception {var a=new Client("Ana");String code=create(a,true);a.model();a.send("type","start");var r=room(code);r.start=System.currentTimeMillis()-1000;r.deadline=r.start+15000;var d=r.drawings.values().iterator().next();a.send("type","guess","roundId",r.roundId.toString(),"label",d.word,"confidence",.99);assertFalse(d.done);assertEquals(0,d.points);}
}
