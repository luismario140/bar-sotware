import type { OpenAccount, Product } from '../services/catalog'

export const paymentLabel = (method?: string | null) => method === 'EFECTIVO' ? 'Efectivo' : method === 'TRANSFERENCIA' ? 'Transferencia' : 'No registrado'

export function accountProduct(product: Product, account: OpenAccount | null): Product {
  let quantity = 0
  let unitPriceMinor = product.unitPriceMinor
  for (const line of account?.lines ?? []) {
    const michelada = line.product.category.trim().normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLocaleLowerCase('es') === 'micheladas'
    if (michelada && line.beverage?.id === product.id) quantity += line.quantity
    else if (!michelada && line.product.id === product.id) {
      quantity += line.quantity
      unitPriceMinor = line.unitPriceMinor
    }
  }
  return quantity ? { ...product, quantityRemaining: product.quantityRemaining + quantity, unitPriceMinor } : product
}
