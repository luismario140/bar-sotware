const uuid = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/
const operations = new Set(['voidSale', 'appearance', 'saveAppearance', 'list', 'create', 'update', 'status', 'image', 'delete', 'restock', 'checkout', 'sales', 'accounts', 'saveAccount', 'cancelAccount', 'cancelledAccounts', 'categories', 'createCategory', 'deleteCategory', 'inventoryMovements'])

function registerCatalogIpc(ipcMain, window, backend) {
  ipcMain.handle('catalog:request', (event, operation, payload) => {
    if (event.sender !== window.webContents || event.senderFrame !== window.webContents.mainFrame) throw new Error('Origen no autorizado.')
    if (!operations.has(operation)) throw new Error('Operación no permitida.')
    if (operation === 'appearance' || operation === 'list' || operation === 'accounts' || operation === 'cancelledAccounts' || operation === 'categories') {
      if (payload !== undefined) throw new Error('La operación no admite datos.')
    } else if (operation === 'inventoryMovements') {
      if (payload !== undefined && (!payload || typeof payload !== 'object' || Array.isArray(payload) || Object.keys(payload).some(key => !['kind', 'beforeTime', 'beforeId'].includes(key)) || !['RESTOCK', 'SALE'].includes(payload.kind) || (payload.beforeTime === undefined) !== (payload.beforeId === undefined) || (payload.beforeTime !== undefined && (!Number.isSafeInteger(payload.beforeTime) || payload.beforeTime < 0 || typeof payload.beforeId !== 'string' || !uuid.test(payload.beforeId))))) throw new Error('Consulta de movimientos inválida.')
    } else if (operation === 'sales') {
      if (payload !== undefined && (!payload || typeof payload !== 'object' || Array.isArray(payload) ||
          Object.keys(payload).some(key => key !== 'page') || !Number.isInteger(payload.page) || payload.page < 0 || payload.page > 1000000)) throw new Error('La página de ventas no es válida.')
    } else {
      if (!payload || typeof payload !== 'object' || Array.isArray(payload)) throw new Error('Solicitud de producto inválida.')
      if (!['saveAppearance', 'create', 'createCategory', 'deleteCategory', 'checkout', 'saveAccount', 'cancelAccount'].includes(operation) && (typeof payload.id !== 'string' || !uuid.test(payload.id))) throw new Error('Identificador inválido.')
      if (JSON.stringify(payload).length > 8 * 1024 * 1024) throw new Error('La solicitud es demasiado grande.')
    }
    return backend.catalog(operation, payload)
  })
}

module.exports = { registerCatalogIpc }
