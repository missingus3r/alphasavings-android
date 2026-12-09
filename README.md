# AlphaSavings para Android

Tus ahorros en un solo lugar: cajas de ahorro, plazos fijos e inversiones, en pesos uruguayos o dólares, con metas
que te dicen cuánto apartar por mes. Funciona sin internet y se sincroniza con tu propia base MongoDB, la misma que
usa [AlphaSavings de escritorio](https://github.com/missingus3r/alphasavings). Parte de **AlphaSuite** de
[Tiny Moon Labs](https://tinymoonlabs.com).

| Ahorros | Cuentas | Mercados | Ajustes |
|---|---|---|---|
| ![Ahorros](docs/ahorros.png) | ![Cuentas](docs/cuentas.png) | ![Mercados](docs/mercados.png) | ![Ajustes](docs/ajustes.png) |

<sub>Las capturas usan datos de ejemplo.</sub>

## Qué tiene

- **Cuentas** de banco o billetera con su número (botón para copiarlo), en pesos o dólares.
- **Ingresos y retiros** con el porcentaje de cambio contra el saldo anterior.
- **Plazo fijo**: tasa anual del banco, fecha de constitución y vencimiento. Muestra el interés ganado hasta hoy,
  lo que vas a tener al vencer y cuántos días faltan (interés simple).
- **Inversión**: monto y rendimiento anual, con la ganancia estimada a hoy (interés simple, o compuesto si la marcás así: se capitaliza cada día).
- **Metas** en pesos o dólares para una fecha, con la conversión a la otra moneda, cuánto te falta y cuánto ahorrar
  por mes y por semana. Se recalcula sola a medida que pasa el tiempo.
- **Mercados**: cripto (Binance), bolsa y metales (Yahoo Finance) en vivo, con el gramo de oro y plata en pesos.
- **Ajustes**: 16 temas de colores planos (las letras salen solas en negro o blanco según el fondo, para que siempre contrasten), probar la conexión a la base y cambiar su dirección.
- Responsive: en tablet o apaisado las tarjetas se acomodan en columnas.
- **Ordenar** metas arrastrando (⇅), y las cuentas **por banco** con flechas (primero los bancos y, dentro de cada uno, sus cuentas); en las metas, el orden es la **prioridad** (#1, #2…).
- **Metas con %** de los ahorros y **reparto inteligente** de cada ingreso: primero la cuota del mes de cada meta por prioridad, después se repone el fondo de emergencia y el resto adelanta las metas (con un piso mínimo para el fondo).
- **Fondo de emergencia** (% del total, sincronizado en la colección `ajustes`): un retiro general baja todo en proporción, uno "del fondo" baja solo el fondo.
- **Corregir** montos o movimientos sin que cuenten como ingreso o retiro.
- **Ojito** para ocultar montos, cuentas en vista **compacta** (dos por fila), metas, fondo y grupos de Mercados **plegables**.
- **Mercados**: dólar y otras monedas, gráfico con rangos (24 h a Máx) que recuerda el último activo, y calculadora entre monedas, cripto y metales.
- Tema **Negro total** (OLED) y la versión en Ajustes → Acerca de.
- **Plazo fijo vencido**: al abrir la app pregunta si **extenderlo** (el interés pasa al capital y sigue con fechas nuevas) o **cerrarlo** (la plata va a la caja del mismo banco, o a la cuenta que elijas, sin desacomodar el reparto). Los cerrados quedan en **Cerradas**, con su historial.
- Cuentas **agrupadas por banco** en una tarjeta que se abre, con el saldo del banco por moneda.
- La ganancia estimada y el interés ganado van en una **etiqueta ámbar**, aparte de los ingresos en verde.
- Cada cuenta con el **color de su tipo** de fondo: caja de ahorro azul, plazo fijo violeta, inversión rosa, con una leyenda arriba de la lista.

## Compilar

Necesitás JDK 21 y el SDK de Android (compileSdk 37). Creá `local.properties` con:

```properties
sdk.dir=C\:\ruta\al\Android\Sdk
MONGO_URI=mongodb+srv://usuario:contraseña@tu-cluster.mongodb.net/
```

```bat
gradlew assembleDebug             :: APK para el teléfono (arm64)
gradlew assembleDebug -Pemu       :: también para el emulador (x86)
gradlew assembleDebug -PnoMongo   :: sin base (solo local)
gradlew testDebugUnitTest         :: pruebas
```

La URI también se puede cargar o cambiar desde la app (Ajustes → Base de datos); queda guardada solo en el teléfono.
Siempre se usa la base `ahorros`, con las colecciones `cuentas`, `movimientos`, `metas` y `ajustes`.

## Cómo sincroniza

Todo se guarda primero en el teléfono. Al abrir la app, un ratito después de cada cambio y cada 2 minutos se cruza
con Mongo: gana el cambio más nuevo (`updatedAt`) y lo borrado queda marcado (`deleted`) para que no vuelva.

Kotlin + Jetpack Compose, driver oficial de MongoDB para Kotlin (con Netty y dnsjava para que ande en Android) y
OkHttp para los websockets de Mercados. Los canales de Yahoo no son oficiales y pueden cambiar sin aviso. Nada de
esto es consejo financiero.

## Licencia

MIT © missingus3r
