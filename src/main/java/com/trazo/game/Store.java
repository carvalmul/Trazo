package com.trazo.game;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.util.*;
@Repository
public class Store {
    private final JdbcTemplate db; private final ObjectMapper json;
    public Store(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
    public void recover(){db.update("UPDATE partida SET estado='ABANDONADA', finalizada=now() WHERE estado IN ('LOBBY','DRAW','REPLAY','SCORES')");}
    private String hash(String token){
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public void player(GameServer.Player p){db.update("INSERT INTO jugador(id,nombre,avatar,token_hash) VALUES (?,?,?,?) ON CONFLICT(id) DO NOTHING",p.id,p.name,p.avatar,hash(p.token));}
    public GameServer.Player findPlayer(String token){
        var matches=db.query("SELECT id,nombre,avatar FROM jugador WHERE token_hash=?",(rs,i)->new GameServer.Player(rs.getObject("id",UUID.class),token,rs.getString("nombre"),rs.getString("avatar")),hash(token));
        return matches.isEmpty()?null:matches.getFirst();
    }
    @Transactional public void create(GameServer.Room r,GameServer.Player p){
        db.update("INSERT INTO partida(id,codigo,nombre,publica,dificultad,segundos,rondas,max_jugadores,estado) VALUES (?,?,?,?,?,?,?,?,?)",r.id,r.code,r.name,r.publicRoom,r.difficulty,r.seconds,r.totalRounds,r.maxPlayers,r.phase);
        join(r,p);
    }
    public void join(GameServer.Room r,GameServer.Player p){db.update("INSERT INTO participante(partida_id,jugador_id) VALUES (?,?) ON CONFLICT DO NOTHING",r.id,p.id);}
    public void phase(GameServer.Room r){db.update("UPDATE partida SET estado=?, finalizada=CASE WHEN ? IN ('FINAL','ABANDONADA') THEN now() ELSE finalizada END WHERE id=?",r.phase,r.phase,r.id);}
    @Transactional public void round(GameServer.Room r,long end){
        db.update("INSERT INTO ronda(id,partida_id,numero,inicio,fin) VALUES (?,?,?,?,?)",r.roundId,r.id,r.round,new Timestamp(r.start),new Timestamp(end));
        for(var d:r.drawings.values()){
            String events;
            try{events=json.writeValueAsString(d.events);}catch(Exception e){throw new IllegalStateException(e);}
            db.update("INSERT INTO dibujo(ronda_id,jugador_id,palabra,puntos,acierto_ms,eventos) VALUES (?,?,?,?,?,CAST(? AS jsonb))",r.roundId,d.player.id,d.word,d.points,d.hit,events);
            db.update("UPDATE participante SET puntos=puntos+? WHERE partida_id=? AND jugador_id=?",d.points,r.id,d.player.id);
        }
        db.update("UPDATE partida SET estado='REPLAY' WHERE id=?",r.id);
    }
    public List<Map<String,Object>> history(UUID player){return db.queryForList("SELECT p.nombre,p.dificultad,p.creada,p.finalizada,s.puntos FROM partida p JOIN participante s ON p.id=s.partida_id WHERE s.jugador_id=? AND p.estado='FINAL' ORDER BY p.finalizada DESC LIMIT 20",player);}
}
