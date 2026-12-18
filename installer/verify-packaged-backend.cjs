const assert = require('node:assert/strict')
const { mkdtempSync, rmSync } = require('node:fs')
const { tmpdir } = require('node:os')
const path = require('node:path')
const { DatabaseSync } = require('node:sqlite')
const { startBackend } = require('../desktop/src/backend.cjs')

async function verifyPackage(resourcesPath) {
  const parent = path.resolve(tmpdir())
  const dataDirectory = mkdtempSync(path.join(parent, 'appbarpos-package-check-'))
  assert.equal(path.dirname(dataDirectory), parent)
  assert.ok(path.basename(dataDirectory).startsWith('appbarpos-package-check-'))
  try {
    const backend = await startBackend({ packaged: true, resourcesPath, dataDirectory })
    try {
      assert.equal((await backend.health()).status, 'UP')
      const session = await backend.auth('session')
      assert.ok(session.ok)
      assert.equal(session.body.configured, false, 'Ya existe un administrador')
    } finally {
      await backend.stop()
    }
    const db = new DatabaseSync(path.join(dataDirectory, 'data', 'bar.db'), { readOnly: true })
    try {
      const names = db.prepare('SELECT name FROM catalog_category ORDER BY name').all().map(row => row.name)
      assert.deepEqual(names, ['Bebidas sin alcohol - energizantes', 'Cervezas', 'Micheladas'])
      for (const table of ['administrator', 'sellers', 'product', 'sale_presentation', 'inventory_sale',
        'inventory_movement', 'sale_void', 'customer_account', 'appearance']) {
        assert.equal(db.prepare('SELECT COUNT(*) AS total FROM ' + table).get().total, 0, 'Datos inesperados en ' + table)
      }
    } finally {
      db.close()
    }
    console.log('Instalación nueva verificada con las tres categorías fijas y sin datos del negocio.')
  } finally {
    rmSync(dataDirectory, { recursive: true, force: true })
  }
}

module.exports = verifyPackage
if (require.main === module) {
  verifyPackage(path.join(__dirname, 'release', 'win-unpacked', 'resources'))
    .catch(error => { console.error(error); process.exitCode = 1 })
}
