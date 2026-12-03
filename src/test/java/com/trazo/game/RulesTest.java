package com.trazo.game;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RulesTest {
 @Test void earlyScoresHigher(){assertTrue(Rules.points(2000,30000)>Rules.points(15000,30000));}
 @Test void timeoutIsZero(){assertEquals(0,Rules.points(30000,30000));assertEquals(0,Rules.points(31000,30000));}
 @Test void validRange(){assertEquals(1000,Rules.points(0,30000));assertEquals(100,Rules.points(29999,30000));}
 @Test void confidenceMatters(){assertFalse(Rules.correct("cat","cat",.44));assertTrue(Rules.correct("cat","cat",.45));assertFalse(Rules.correct("cat","dog",.99));}
 @Test void labelsNormalize(){assertTrue(Rules.correct("traffic light"," TRAFFIC_LIGHT ",.8));}
 @Test void invalidConfidence(){assertFalse(Rules.correct("cat","cat",Double.NaN));assertFalse(Rules.correct("cat","cat",1.1));}
}
