# Polymer Patch: Create Fly Crafts & Additions (26.3)

Parche **solo de servidor** para que clientes vanilla (o con Create Fly, sin el addon)
puedan jugar en un servidor con *Create Fly: Crafts & Additions*, usando Create Polymerized.

## Compilar

1. Instala JDK 25.
2. Mete en `libs/` los jars indicados en `libs/README.txt` (createpoly y Create Fly 6.0.9-3).
3. `./gradlew build` (Windows: `.\gradlew.bat build`). El jar queda en `build/libs/`.

El wrapper apunta a Gradle 9.9.4 (el que pediste); Polymerized usa 9.5.1.
Si esa versión no se descarga, cambia `distributionUrl` en `gradle/wrapper/gradle-wrapper.properties`.

## Instalar en el servidor

Create Fly 6.0.9-3, Fabric API, Polymer 0.18.7+26.3, Create Polymerized, el jar original
de CC&A para 26.3 y este parche.

## Qué hace

- `CAHandshakeMixin`: anula el handshake de CC&A, que expulsa a cualquier cliente sin el mod.
- Proyecta por id todo lo de `createaddition` sobre stand-ins vanilla (tabla en `StandIns.java`):
  bloques, items, block entity types, sonidos, efecto Shocking y fluidos.
- Al arrancar, el log avisa de otros registros con entradas de CC&A que no se proyectan.

## Lo que NO está hecho (v1)

- Cables y conectores: no se ven. Habrá que pintarlos con virtual entities de Polymer.
- Items: texturas reales vía resource pack. Bloques con variantes simples (motor, alternador, bomba, servo, laminadora, Tesla, interfaz, adaptador): se envían al cliente como una barrera invisible (colisión de cubo) y el modelo del item se dibuja encima con un item display, eje incluido (estático). Cubos reales y quemador: estado opaco de Polymer Blocks. Conectores, acumulador y tartas: una entidad de modelo por cada parte "multipart" que coincide con el estado. Alambre de espino y relé siguen con stand-in.
- Animaciones (alternador, motores, bobina Tesla), Ponder, gafas/HUD de energía.
- Payloads de red propios de CC&A hacia el cliente (energía, tiempo restante).
- Comandos de CC&A y periféricos de ComputerCraft: sin probar con clientes vanilla.
- Recipe types / serializers: no se tocan; si fallan con un cliente vanilla, el error nombra el registro.

## Prueba mínima

Entra con un cliente vanilla y con uno solo-Create: login, inventario, colocar cada bloque,
reconectar cambiando de cliente. El log de arranque indica qué falta.

## Licencia y atribución

MIT. Este proyecto **no copia código** de CC&A (solo usa sus ids de registro). Si más adelante
copias código de `chaevsfe/createaddition`, sigue su `AGENTS.md`/`NOTICE` (cabecera de atribución).

## Resource pack instalado a mano

El servidor no puede saber si el cliente tiene el pack instalado a mano, así que el parche
crea `config/createaddition_polymerized.properties` con `assume_resource_pack=true` y envía los
modelos a todos. Con `false`, solo los reciben los clientes a los que el servidor les envió el pack.

Cada vez que cambies el parche o los mods, regenera el pack (`/polymer generate-pack`, permiso 3)
y vuelve a instalar el nuevo en los clientes: los estados de bloque que usa Polymer pueden cambiar.

## Ejes animados (0.3.0)

Motor, alternador y laminadora separan el cuerpo (modelo del bloque) de los ejes/rodillos
(elementos del modelo del item que usan la textura `axis`). Los ejes giran según
`KineticBlockEntity#getSpeed()`. Se generan modelos nuevos en el pack bajo el namespace
`createaddition_polymerized`, así que hay que regenerar el pack.

Si algún eje gira al revés, añade `reverse_rotation=true` (el valor por defecto ya está invertido respecto al signo de Create) a `config/createaddition_polymerized.properties`.

## Conectores y acumulador (0.4.0)

Los blockstates multipart se leen por completo (`when` con valores `a|b`, `OR` y `AND`). Cada parte
que coincide con el estado se dibuja como una entidad de modelo con el modelo del bloque. Además,
cuando un bloque cambia de estado sin cambiar de bloque (girarlo con la llave, encender el conector
de luz, cambiar el modo entrada/salida), las entidades se reconstruyen. Antes quedaban con el
estado antiguo. Los cables entre conectores siguen sin dibujarse.

## Cables (0.5.0)

Los conectores leen sus conexiones (`IWireNode`) por reflexión y dibujan cada cable con segmentos
de entidades de modelo, siguiendo la misma curva que el renderer original. Se revisan cada medio
segundo, así que un cable nuevo tarda un poco en aparecer. Cada cable solo lo dibuja el extremo
con la posición menor. Tipos: cobre, oro, electrum y navideño (sin las luces de colores todavía).
Los modelos y texturas se generan en el pack (`createaddition_polymerized:wire/...`), así que hay
que regenerarlo. `render_wires=false` en la configuración apaga los cables.

### 0.5.1

- Las texturas PNG de los cables se escriben a mano (sin `javax.imageio`), por si el servidor no
  tiene el módulo de imágenes de Java.
- `wire_brightness` (por defecto 1.0) multiplica los colores al generar el pack.
- El cable que se arrastra entre dos conectores con la bobina en la mano se dibuja desde el
  servidor, solo para ese jugador, y se actualiza cada tick.

### 0.5.2

- Las texturas de los cables van en `textures/block/wire/`: el cliente solo carga texturas de
  modelos desde `textures/block` y `textures/item` (con la 0.5.1 salía "Missing textures in model").
- El cable que se arrastra sale de la mano que sujeta la bobina, a la altura de la cintura.

### 0.6.0

- Colores de oro y electrum intercambiados.
- Relé de redstone, alambre de espino y bobina Tesla se dibujan con el modelo de bloque de cada
  estado (el relé cambia entre encendido y apagado, la Tesla según `powered`). El relé también dibuja
  sus cables.
- `barbed_wire_solid=false` devuelve el alambre al reemplazo vanilla sin colisión. Con `true` el
  jugador no puede atravesarlo (el cliente ve un bloque sólido).
- Se añade `ARCHITECTURE.md`.

### 0.7.0

- El generador de creativo ya no deja ver el subsuelo: su modelo no llena el cubo, así que pasa al
  sistema de barrera + modelo. El quemador líquido (su modelo no tiene geometría, la dibuja un
  renderer de cliente) vuelve al reemplazo vanilla, que se ve.
- Información de las gafas: motor, servomotor, alternador, bomba eléctrica, conectores, relé,
  acumulador, bobina Tesla y quemador líquido muestran su información de energía en el HUD de
  Create Polymerized. Se engancha con un mixin a `PolymerGogglesContent.tooltip`, porque Polymerized
  no ofrece ningún gancho para addons. `goggles=false` en la configuración lo desactiva.

### 0.8.0

- **Zumbido** de motor y alternador: el original lo reproduce en bucle desde el cliente, así que el
  servidor lo lanza cada 9,5 s mientras el bloque gira (`motor_hum=false` lo apaga).
- **Partículas** (ejemplo): el laminador lanza partículas del item que está prensando, enviadas
  desde el servidor (`particles=false` las apaga).
- **Fluidos** (aceite de semilla y bioetanol): el cliente ve agua y encima se dibuja un cubo con la
  textura animada de cada fluido, con la altura del nivel del bloque.

### 0.8.1

- Gafas: las clases, métodos y campos que se buscan por reflexión se guardan en una caché. Antes se
  buscaban de nuevo en cada tick mientras se miraba un bloque.

### 0.8.2

- Fluidos: el cubo de cada fluido tiene ahora la altura de la esquina más alta de la superficie de
  agua que hay debajo (se calcula como el renderer de fluidos de vanilla), así que el agua ya no asoma
  entre los escalones. Se recalcula cada 4 ticks por si cambian los vecinos.

### 0.8.3

- Arreglo de un cuelgue de la 0.8.2: la altura de los fluidos le pedía al mundo chunks vecinos mientras
  se construía un chunk (Polymer crea las entidades desde el constructor del chunk), y el servidor se
  quedaba esperando hasta que lo paraba el watchdog. Ahora solo se consultan chunks ya cargados
  (`getChunkNow`); los que faltan cuentan como "sin fluido" y la altura se corrige a los pocos ticks.
  Regla general: nada que se ejecute al crear el holder puede pedir chunks al mundo.
