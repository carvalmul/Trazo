CREATE TABLE IF NOT EXISTS jugador (
  id UUID PRIMARY KEY, nombre VARCHAR(24) NOT NULL, avatar VARCHAR(12) NOT NULL,
  token_hash CHAR(64) UNIQUE NOT NULL, creado TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS partida (
  id UUID PRIMARY KEY, codigo VARCHAR(6) NOT NULL, nombre VARCHAR(40) NOT NULL,
  publica BOOLEAN NOT NULL, dificultad VARCHAR(12) NOT NULL, segundos INTEGER NOT NULL,
  rondas INTEGER NOT NULL, max_jugadores INTEGER NOT NULL, estado VARCHAR(16) NOT NULL,
  creada TIMESTAMPTZ NOT NULL DEFAULT now(), finalizada TIMESTAMPTZ
);
CREATE TABLE IF NOT EXISTS participante (
  partida_id UUID REFERENCES partida(id), jugador_id UUID REFERENCES jugador(id),
  puntos INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(partida_id,jugador_id)
);
CREATE TABLE IF NOT EXISTS ronda (
  id UUID PRIMARY KEY, partida_id UUID NOT NULL REFERENCES partida(id), numero INTEGER NOT NULL,
  inicio TIMESTAMPTZ NOT NULL, fin TIMESTAMPTZ NOT NULL, UNIQUE(partida_id,numero)
);
CREATE TABLE IF NOT EXISTS dibujo (
  ronda_id UUID REFERENCES ronda(id), jugador_id UUID REFERENCES jugador(id),
  palabra VARCHAR(80) NOT NULL, puntos INTEGER NOT NULL, acierto_ms BIGINT,
  eventos JSONB NOT NULL, PRIMARY KEY(ronda_id,jugador_id)
);
CREATE INDEX IF NOT EXISTS partida_fecha_idx ON partida(creada DESC);
