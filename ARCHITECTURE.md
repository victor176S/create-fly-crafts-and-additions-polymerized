# Cómo está hecho este parche (resumen para quien lo use de ejemplo)

Parche solo de servidor que hace que *Create Fly: Crafts & Additions* (CC&A, namespace
`createaddition`) funcione con clientes vanilla, usando Create Polymerized y Polymer 0.18.x.
No copia código de CC&A y no compila contra él: todo se busca por id de registro, por nombre de
clase (mixin) o por reflexión. Nota: no ha sido revisado por un humano línea a línea; varias
decisiones se ajustaron probando en el juego.

## Piezas

| Archivo | Qué hace |
|---|---|
| `CreateAdditionPolymerized` | Entrypoint. Recorre los registros de `createaddition` y proyecta cada entrada. |
| `mixin/CAHandshakeMixin` | Anula el handshake de CC&A (expulsa a clientes sin el mod). Sin esto nadie entra. |
| `StandIns` | Item/bloque/sonido vanilla de reemplazo para clientes sin pack. |
| `BlockModels` | Lee `blockstates/*.json` de CC&A (variants y multipart) y da modelo y rotación por estado. |
| `BlockDisplays` + `DisplayHolder` | Bloque = barrera invisible (colisión de cubo) + entidades de modelo dibujadas encima. |
| `Rotors` + `KineticSpeed` | Separa el cuerpo de los ejes y los hace girar con `getSpeed()` (reflexión). |
| `Wires`, `HeldWires` | Cables entre conectores y el cable en la mano, con segmentos de entidades. |
| `AddonGoggles`, `GogglesCapture(Access)` | Información de energía de las gafas, vía mixin sobre `PolymerGogglesContent`. |
| `Effects` | Zumbido y partículas que el original genera en el cliente, enviados desde el servidor. |
| `Config` | `config/createaddition_polymerized.properties`. |

## Decisiones y por qué

- **Barrera + display en vez de estados de bloque de Polymer.** Los estados opacos (note block)
  ocultan las caras vecinas y se veía el subsuelo bajo modelos pequeños; los no opacos (hojas)
  ya los había gastado Create Polymerized. Coste: colisión y selección de cubo completo.
- **Los modelos de item de CC&A incluyen los ejes**; los de bloque no (los dibuja un renderer de
  cliente). El parche genera modelos de eje con los elementos que usan la textura `axis` y gira
  esas entidades.
- **Signo del giro:** se calcula según hacia qué lado del eje apunta el bloque (este/sur/arriba
  positivo, oeste/norte/abajo negativo) y el signo global se ajustó en el juego.
- **Polymer no recrea el holder** si el bloque cambia de estado sin cambiar de bloque: hay que
  reconstruir en `notifyUpdate(BLOCK_STATE_UPDATE)`.
- **Cables:** cada extremo guarda la conexión; solo dibuja el de posición menor. Se consulta cada
  10 ticks. Misma curva que el renderer original, en 6–16 segmentos.

## Errores que ya pasaron (no repetir)

- Crear `ItemStack` durante el arranque falla (`Components not bound yet`): guardar solo ids.
- Los archivos del resource pack deben registrarse en el arranque, no al cargar el primer bloque.
- Las texturas de modelos solo se cargan desde `textures/block` y `textures/item`.
- Con el pack instalado a mano, Polymer no sabe si el cliente lo tiene: `assume_resource_pack`.
- Hay que regenerar el pack (`/polymer generate-pack`) tras cada cambio de mods o del parche.
- Colores de cables: oro y electrum van intercambiados respecto a `WireType` (comprobado en juego).

- **Gafas:** la información de CC&A se calcula en clases de cliente; aquí se reconstruye leyendo los
  block entities por reflexión y capturando los paquetes que enviarían (`GogglesCapture`). Polymerized
  no tiene gancho para addons, por eso hay un mixin sobre su clase interna.
- **Solo son cubos reales** los modelos que llenan las seis caras (se comprobó con los JSON): un
  estado opaco con un modelo más pequeño deja ver el subsuelo.

- **Nada que se ejecute al crear el holder puede pedir chunks al mundo** (`createElementHolder` se llama
  desde el constructor de `LevelChunk`): `getBlockEntity`, `getFluidState`, etc. sobre posiciones sin
  cargar bloquean el hilo del servidor. Lo que dependa del mundo va en `onTick` o usa `getChunkNow`.

## Límites conocidos

- Sin animación del indicador del acumulador, luces del cable navideño ni cambios de color por carga.
- El alambre de espino es sólido para el jugador con `barbed_wire_solid=true` (por defecto).
- Reflexión sobre `KineticBlockEntity#getSpeed`, `IWireNode`, `Util.getWireNodeOfSpools`:
  si CC&A o Create Fly cambian esos nombres, los ejes o los cables dejan de dibujarse (el log avisa).
- Sonidos, comandos y red propia de CC&A sin probar con clientes vanilla.
