const { spawn } = require('node:child_process')
const { createInterface } = require('node:readline')
const { randomBytes } = require('node:crypto')
const { existsSync, mkdtempSync, copyFileSync, unlinkSync, rmdirSync } = require('node:fs')
const { tmpdir } = require('node:os')
const path = require('node:path')

async function startBackend({ packaged, resourcesPath, dataDirectory }) {
  const jar = packaged
    ? path.join(resourcesPath, 'backend', 'appbarpos-backend.jar')
    : path.resolve(__dirname, '../../backend/target/appbarpos-backend-runtime.jar')
  const java = packaged
    ? path.join(resourcesPath, 'runtime', 'bin', 'java.exe')
    : process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', 'java.exe') : 'java'
  if (!existsSync(jar)) throw new Error('Falta compilar el backend. Ejecuta .\\mvnw.cmd verify en backend/.')
  if (packaged && !existsSync(java)) throw new Error('El paquete no contiene el runtime Java requerido.')
  let runtimeDirectory
  let executableJar = jar
  const cleanRuntimeCopy = () => {
    if (!runtimeDirectory) return
    try { unlinkSync(executableJar); rmdirSync(runtimeDirectory); runtimeDirectory = undefined }
    catch { console.warn('[AppBarPOS] La copia temporal de Java se conserva hasta poder liberarla.') }
  }
  if (!packaged) {
    runtimeDirectory = mkdtempSync(path.join(tmpdir(), 'AppBarPOS-runtime-'))
    executableJar = path.join(runtimeDirectory, 'backend.jar')
    try { copyFileSync(jar, executableJar) } catch (error) { cleanRuntimeCopy(); throw error }
  }
  const token = randomBytes(32).toString('hex')
  const child = spawn(java, ['--enable-native-access=ALL-UNNAMED', '-jar', executableJar], {
    windowsHide: true,
    stdio: ['ignore', 'pipe', 'pipe'],
    env: {
      ...process.env,
      APPBARPOS_PORT: '0',
      APPBARPOS_API_TOKEN: token,
      APPBARPOS_DATA_DIR: dataDirectory,
    },
  })
  child.once('exit', cleanRuntimeCopy)
  child.once('error', cleanRuntimeCopy)
  let expectedExit = false
  let exitError
  const unexpectedExit = new Promise((_, reject) => { exitError = reject })
  // Registrar de inmediato para evitar rechazos sin observador durante el arranque.
  unexpectedExit.catch(() => {})
  const port = await new Promise((resolve, reject) => {
    const timeout = setTimeout(() => {
      child.kill()
      reject(new Error('El backend no estuvo disponible en 5 minutos. Consulta logs/backend.log en la carpeta de datos de AppBarPOS.'))
    }, 300000)
    child.once('error', (error) => { clearTimeout(timeout); reject(error) })
    child.once('exit', (code) => {
      clearTimeout(timeout)
      const error = new Error(`El backend se detuvo (código ${code}). Consulta logs/backend.log.`)
      reject(error)
      if (!expectedExit) exitError(error)
    })
    child.stderr.on('data', (chunk) => process.stderr.write(chunk))
    const lines = createInterface({ input: child.stdout })
    lines.on('line', (line) => {
      const match = /^APPBARPOS_READY=(\d+)$/.exec(line)
      if (match) {
        clearTimeout(timeout)
        resolve(Number(match[1]))
      }
    })
  })
  const origin = `http://127.0.0.1:${port}`
  let sessionCookie = ''
  async function request(relative, method, payload, image = false, timeout = 20000) {
    const response = await fetch(origin + relative, {
      method,
      headers: {
        'X-AppBarPOS-Token': token,
        ...(payload ? { 'Content-Type': 'application/json' } : {}),
        ...(sessionCookie ? { Cookie: sessionCookie } : {}),
      },
      body: payload ? JSON.stringify(payload) : undefined,
      signal: AbortSignal.timeout(timeout),
    })
    for (const cookie of response.headers.getSetCookie()) {
      if (cookie.startsWith('APPBARPOS_SESSION=')) sessionCookie = cookie.split(';')[0]
    }
    const body = response.status === 204 || response.status === 202 ? null : image && response.ok
      ? 'data:image/png;base64,' + Buffer.from(await response.arrayBuffer()).toString('base64')
      : await response.json()
    return { ok: response.ok, status: response.status, body }
  }
  return {
    unexpectedExit,
    async health() {
      const response = await fetch(`${origin}/api/system/health`, { signal: AbortSignal.timeout(5000) })
      if (!response.ok) throw new Error('La base de datos local no está disponible.')
      return response.json()
    },
    async auth(operation, payload) {
      const paths = {
        session: '/api/auth/session', setup: '/api/auth/setup', login: '/api/auth/login',
        logout: '/api/auth/logout', credentials: '/api/auth/credentials',
        'recovery-request': '/api/auth/recovery-request', 'recovery-reset': '/api/auth/recovery-reset', seller: '/api/auth/seller', sellers: '/api/auth/sellers', 'seller-disable': '/api/auth/seller-disable', 'seller-delete': '/api/auth/seller-delete', 'seller-enable': '/api/auth/seller-enable',
      }
      if (!Object.hasOwn(paths, operation)) throw new Error('Operación no permitida.')
      const response = await request(paths[operation], operation === 'session' || operation === 'sellers' ? 'GET' : 'POST', payload)
      if (response.ok && (operation === 'logout' || operation === 'credentials' || operation === 'recovery-reset')) sessionCookie = ''
      return response
    },
    async catalog(operation, payload) {
      if (operation === 'inventoryMovements') return request('/api/products/inventory-movements' + (payload ? '?' + new URLSearchParams(payload).toString() : ''), 'GET')
      if (operation === 'categories') return request('/api/products/categories', 'GET')
      if (operation === 'createCategory') return request('/api/products/categories', 'POST', payload)
      if (operation === 'deleteCategory') return request('/api/products/categories/delete', 'POST', payload)
      if (operation === 'list') return request('/api/products', 'GET')
      if (operation === 'create') return request('/api/products', 'POST', payload)
      if (operation === 'appearance') return request('/api/products/appearance', 'GET')
      if (operation === 'saveAppearance') return request('/api/products/appearance', 'POST', payload)
      if (operation === 'voidSale') return request('/api/products/sales/' + encodeURIComponent(payload.id) + '/void', 'POST', {})
      if (operation === 'checkout') return request('/api/products/sales', 'POST', payload)
      if (operation === 'accounts') return request('/api/products/accounts', 'GET')
      if (operation === 'saveAccount') return request('/api/products/accounts', 'POST', payload)
      if (operation === 'cancelAccount') return request('/api/products/accounts/cancel', 'POST', payload)
      if (operation === 'cancelledAccounts') return request('/api/products/accounts/cancellations', 'GET')
      if (operation === 'sales') {
        const page = payload?.page ?? 0
        if (!Number.isInteger(page) || page < 0 || page > 1000000) throw new Error('La página de ventas no es válida.')
        return request('/api/products/sales?page=' + page, 'GET')
      }
      if (!['update', 'status', 'image', 'delete', 'restock'].includes(operation) || !/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(payload?.id || '')) {
        throw new Error('Operación de catálogo no permitida.')
      }
      const { id, ...body } = payload
      const relative = `/api/products/${id}`
      if (operation === 'image') return request(relative + '/image', 'GET', undefined, true)
      if (operation === 'delete') return request(relative, 'DELETE', body)
      if (operation === 'restock') return request(relative + '/restock', 'POST', body)
      return request(relative + (operation === 'status' ? '/status' : ''), operation === 'status' ? 'POST' : 'PUT', body)
    },
    async backups(operation, payload) {
      const routes = { list: '', create: '/create', inspect: '/inspect', prepareRestore: '/prepare-restore', cancelRestore: '/cancel-restore' }
      if (!Object.hasOwn(routes, operation)) throw new Error('Operación no permitida.')
      return request('/api/backups' + routes[operation], operation === 'list' ? 'GET' : 'POST', payload, false, 300000)
    },
    async stop() {
      expectedExit = true
      if (child.exitCode !== null || child.signalCode !== null) return
      const exited = new Promise((resolve) => child.once('exit', resolve))
      try {
        await fetch(`${origin}/api/system/shutdown`, {
          method: 'POST',
          headers: { 'X-AppBarPOS-Token': token },
          signal: AbortSignal.timeout(2000),
        })
      } catch { /* Aplicar límite de cierre aun si el servicio dejó de responder. */ }
      let timer
      await Promise.race([
        exited,
        new Promise((resolve) => { timer = setTimeout(() => { child.kill(); resolve() }, 12000) }),
      ])
      clearTimeout(timer)
      if (child.exitCode === null && child.signalCode === null) {
        let finalTimer
        await Promise.race([exited, new Promise(resolve => { finalTimer = setTimeout(resolve, 5000) })])
        clearTimeout(finalTimer)
        if (child.exitCode === null && child.signalCode === null) throw new Error('No se pudo detener el servicio local de forma segura.')
      }
    },
  }
}

module.exports = { startBackend }
