import type { InventoryMovement } from '../services/catalog'
import { displayName } from './names.ts'
import { sheet, zip } from './salesExport.ts'

export async function collectInventoryMovements(kind: InventoryMovement['kind'], fetchBatch: (query: { kind: InventoryMovement['kind']; beforeTime?: number; beforeId?: string }) => Promise<InventoryMovement[]>): Promise<InventoryMovement[]> {
  const movements: InventoryMovement[] = []
  let cursor: { beforeTime?: number; beforeId?: string } = {}
  while (true) {
    const batch = await fetchBatch({ kind, ...cursor })
    movements.push(...batch)
    if (batch.length < 500) return movements
    const last = batch[batch.length - 1]
    if (last.id === cursor.beforeId && last.occurredAt === cursor.beforeTime) throw new Error('No se pudo avanzar en el historial de inventario.')
    cursor = { beforeTime: last.occurredAt, beforeId: last.id }
  }
}

export function inventoryWorkbook(movements: InventoryMovement[], kind: InventoryMovement['kind']): Uint8Array<ArrayBuffer> {
  const date = new Intl.DateTimeFormat('es-CO', { dateStyle: 'short', timeStyle: 'medium', timeZone: 'America/Bogota' })
  const rows: (string | number)[][] = [['Fecha y hora (Bogotá)', 'Producto', 'Cantidad', 'Usuario', 'ID del movimiento']]
  for (const item of movements) rows.push([date.format(item.occurredAt), displayName(item.product), item.quantity, item.actor ? displayName(item.actor) : 'Usuario no registrado', item.id])
  const name = kind === 'RESTOCK' ? 'Entradas' : 'Salidas'
  return zip({
    '[Content_Types].xml': '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>',
    '_rels/.rels': '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>',
    'xl/workbook.xml': `<?xml version="1.0"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${name}" sheetId="1" r:id="rId1"/></sheets></workbook>`,
    'xl/_rels/workbook.xml.rels': '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>',
    'xl/worksheets/sheet1.xml': sheet(rows),
  })
}
