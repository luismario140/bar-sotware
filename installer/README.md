# Preparación del instalador

Electron Builder está configurado para NSIS Windows x64. La configuración vive en
electron-builder.yml. deleteAppDataOnUninstall=false y la ruta externa de datos
preservan el directorio del negocio; esto debe verificarse en Windows limpio en la
fase de instalador. No hay hooks que borren o muevan la base.

Una instalación nueva comienza sin usuarios, productos, cuentas ni ventas. Solo
incluye las categorías fijas Micheladas, Cervezas y Bebidas sin alcohol - energizantes.
El cliente configura su administrador y añade el inventario. Reinstalar o actualizar
con una carpeta de datos existente conserva los datos del cliente.

Prepara el runtime desde la raíz con `python installer/prepare-runtime.py` (Python 3.11+
y una carpeta installer/runtime todavía inexistente). Compila el backend y el frontend
antes de empaquetar. Usa Node 22.13+ para la comprobación con node:sqlite.

Desde desktop/:

```powershell
npm run pack:win
npm run dist:win
```

El primero prepara una carpeta de aplicación; el segundo genera NSIS. Ambos requieren
frontend/dist y backend/target/appbarpos-backend-runtime.jar, más un runtime Java completo
Windows x64 en installer/runtime (excluido de Git). El paquete utilizará
resources/runtime/bin/java.exe y no el Java del sistema.

desktop/scripts/verify-resources.cjs impide empaquetar si faltan componentes. El hook
reside dentro de desktop porque Electron Builder exige que esté en su raíz de trabajo.
Después del empaquetado, verify-package.cjs inicia el Java y el backend del paquete
en una carpeta temporal aislada y comprueba la base recién creada antes de generar
el instalador. Para repetir la prueba ejecuta `node installer/verify-packaged-backend.cjs`
desde la raíz. Los scripts de prueba de ventas quedan fuera del instalador.

Pendientes antes de distribuir:

- Elegir distribución y versión de Java, revisar redistribución, licencia y avisos.
- Confirmar la arquitectura del runtime. El script de preparación valida el SHA-256.
- Si se reduce con jlink, comprobar módulos de Java y compatibilidad de SQLite.
  El procesamiento de imágenes del catálogo requiere java.desktop, además de las
  dependencias del backend. El JAR se instala como resources/backend/appbarpos-backend.jar.
- Probar en Windows 10/11 x64 sin Java, Node ni internet, instalando desde USB.
- Verificar actualización, reinstalación, desinstalación y conservación de datos.
- Decidir firma, iconos y política de versiones; implementar respaldos previos.

La construcción puede descargar herramientas; la instalación y ejecución final serán
offline. No se configura un actualizador online en esta fase.
