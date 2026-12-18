import test from 'node:test'
import assert from 'node:assert/strict'
import { collectInventoryMovements, inventoryWorkbook } from './inventoryExport.ts'
import type { InventoryMovement } from '../services/catalog.ts'

test('exporta todos los bloques y usa el último movimiento como cursor', async () => {
  const movements: InventoryMovement[] = Array.from({ length: 501 }, (_, index) => ({ id: String(index), kind: 'RESTOCK', quantity: index + 1, occurredAt: 1000 - index, product: 'Cerveza', actor: 'Admin' }))
  const queries: unknown[] = []
  const result = await collectInventoryMovements('RESTOCK', async (query) => { queries.push(query); return queries.length === 1 ? movements.slice(0, 500) : movements.slice(500) })
  assert.deepEqual(result, movements)
  assert.deepEqual(queries[1], { kind: 'RESTOCK', beforeTime: 501, beforeId: '499' })
  const workbook = new TextDecoder().decode(inventoryWorkbook(result, 'RESTOCK'))
  assert.ok(workbook.includes('name="Entradas"'))
  assert.ok(workbook.includes('Cerveza'))
  assert.ok(workbook.includes('<v>501</v>'))
})

test('escapa nombres y usa hoja de salidas', () => {
  const workbook = new TextDecoder().decode(inventoryWorkbook([{ id: '1', kind: 'SALE', quantity: 3, occurredAt: 1, product: '<Bebida>', actor: null }], 'SALE'))
  assert.ok(workbook.includes('name="Salidas"'))
  assert.ok(workbook.includes('&lt;Bebida&gt;'))
  assert.ok(workbook.includes('Usuario no registrado'))
})
