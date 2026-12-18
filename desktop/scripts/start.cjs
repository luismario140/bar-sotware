const { spawn, spawnSync } = require('node:child_process')
const { readdirSync, statSync } = require('node:fs')
const path = require('node:path')
const electron = require('electron')

// Electron ejecuta una copia del JAR. Actualizarlo antes de abrir la ventana de desarrollo.
const backend = path.resolve(__dirname, '../../backend')
const jar = statSync(path.join(backend, 'target/appbarpos-backend-runtime.jar'), { throwIfNoEntry: false })
function changedSinceBuild(file) {
  const entry = statSync(file)
  if (entry.mtimeMs > jar.mtimeMs) return true
  return entry.isDirectory() && readdirSync(file).some(name => changedSinceBuild(path.join(file, name)))
}
if (!jar || ['pom.xml', 'src/main', '../database/migrations'].some(file => changedSinceBuild(path.join(backend, file)))) {
  console.info('[AppBarPOS] Compilando los cambios del servicio local...')
  const windows = process.platform === 'win32'
  const build = spawnSync(windows ? 'cmd.exe' : './mvnw',
    windows ? ['/d', '/c', 'mvnw.cmd', '-DskipTests', 'package'] : ['-DskipTests', 'package'],
    { cwd: backend, stdio: 'inherit', windowsHide: true })
  if (build.error) throw build.error
  if (build.status !== 0) process.exit(build.status ?? 1)
}

// Algunas herramientas de desarrollo heredan esta variable para sus propios procesos.
// La ventana de AppBarPOS debe ejecutar Electron, no su modo compatible con Node.
const environment = { ...process.env }
delete environment.ELECTRON_RUN_AS_NODE
console.info('[AppBarPOS] Abriendo la aplicación de escritorio...')
const child = spawn(electron, ['.'], {
  cwd: path.resolve(__dirname, '..'),
  env: environment,
  stdio: 'inherit',
  // Electron es la interfaz visible, no un servicio auxiliar como Java.
  windowsHide: false,
})
child.on('error', (error) => { console.error(error.message); process.exitCode = 1 })
child.on('exit', (code) => { process.exitCode = code ?? 1 })
for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => { if (child.exitCode === null) child.kill(signal) })
}
