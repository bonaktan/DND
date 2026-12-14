<?xml version="1.0" encoding="UTF-8"?>
<tileset version="1.10" tiledversion="1.12.2" name="Raven" tilewidth="384" tileheight="256" tilecount="8" columns="0">
 <grid orientation="orthogonal" width="1" height="1"/>
 <tile id="0">
  <properties>
   <property name="player.idleBack" type="int" value="7"/>
   <property name="player.idleLeft" type="int" value="5"/>
   <property name="player.idleRight" type="int" value="6"/>
   <property name="player.walkBack" type="int" value="3"/>
   <property name="player.walkFront" type="int" value="4"/>
   <property name="player.walkLeft" type="int" value="1"/>
   <property name="player.walkRight" type="int" value="2"/>
  </properties>
  <image source="../../textures/mobs/raven/idle.ase" width="384" height="256"/>
  <objectgroup draworder="index" id="3">
   <object id="3" x="174.333" y="154.333" width="52" height="76.3333"/>
  </objectgroup>
 </tile>
 <tile id="1">
  <image source="../../textures/mobs/raven/walk-left.ase" width="384" height="256"/>
 </tile>
 <tile id="2">
  <image source="../../textures/mobs/raven/walk-right.ase" width="384" height="256"/>
 </tile>
 <tile id="3">
  <image source="../../textures/mobs/raven/walk-back.ase" width="384" height="256"/>
 </tile>
 <tile id="4">
  <image source="../../textures/mobs/raven/walk-front.ase" width="384" height="256"/>
 </tile>
 <tile id="5">
  <image source="../../textures/mobs/raven/idle-left.ase" width="384" height="256"/>
 </tile>
 <tile id="6">
  <image source="../../textures/mobs/raven/idle-right.ase" width="384" height="256"/>
 </tile>
 <tile id="7">
  <image source="../../textures/mobs/raven/idle-back.ase" width="384" height="256"/>
 </tile>
</tileset>
