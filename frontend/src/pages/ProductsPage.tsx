import { useExportName } from '../components/Appearance'
import { displayName } from '../catalog/names'
import { collectInventoryMovements, inventoryWorkbook } from '../catalog/inventoryExport'
import { useCallback, useEffect, useState } from 'react'
import { ProductEditor } from '../catalog/ProductEditor'
import { money } from '../catalog/money'
import { Modal } from '../components/Modal'
import { RestockEditor } from '../catalog/RestockEditor'
import { isFixedCategory, packageLabel, requiresVolume, searchText } from '../catalog/categories'
import { catalogRequest, type Product, type ProductInput, type InventoryMovement } from '../services/catalog'

export function ProductsPage() {
  const exportName = useExportName()
  const [products, setProducts] = useState<Product[]>([])
  const [movements, setMovements] = useState<InventoryMovement[] | null>(null)
  const [movementKind, setMovementKind] = useState<'RESTOCK' | 'SALE'>('RESTOCK')
  const [movementError, setMovementError] = useState('')
  const [movementLoading, setMovementLoading] = useState(false)
  const [movementExporting, setMovementExporting] = useState(false)
  const [movementExportError, setMovementExportError] = useState('')
  const [categories, setCategories] = useState<string[]>([])
  const [newCategory, setNewCategory] = useState('')
  const [addingCategory, setAddingCategory] = useState(false)
  const [categoryDialog, setCategoryDialog] = useState(false)
  const [deleteCategory, setDeleteCategory] = useState<string | null>(null)
  const [categoryError, setCategoryError] = useState('')
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [search, setSearch] = useState('')
  const [category, setCategory] = useState('')
  const [editor, setEditor] = useState<{ product: Product | null; category?: string } | null>(null)
  const [restock, setRestock] = useState<Product | null>(null)
  const [openedCategory, setOpenedCategory] = useState('')
  const [deletion, setDeletion] = useState<{ product: Product; operation: string } | null>(null)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState('')

  async function deleteProduct() {
    if (!deletion || deleting) return
    setDeleting(true); setDeleteError('')
    try {
      await catalogRequest<Product>('delete', { id: deletion.product.id, operationId: deletion.operation, expectedVersion: deletion.product.version })
      setProducts((previous) => previous.filter((product) => product.id !== deletion.product.id))
      setDeletion(null); setMessage('Producto eliminado del inventario.')
    } catch (failure) { setDeleteError(failure instanceof Error ? failure.message : 'No se pudo eliminar el producto.') }
    finally { setDeleting(false) }
  }

  const reload = useCallback(async () => {
    setLoading(true); setError('')
    try { const [items, names] = await Promise.all([catalogRequest<Product[]>('list'), catalogRequest<string[]>('categories')]); setProducts(items); setCategories(names) }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'No se pudo actualizar el inventario.') }
    finally { setLoading(false) }
  }, [])
  useEffect(() => { void reload() }, [reload])
  const upsert = (product: Product) => setProducts((previous) => [...previous.filter((item) => item.id !== product.id), product])

  async function exportMovements() {
    if (movementExporting) return
    setMovementExporting(true); setMovementExportError('')
    try {
      const items = await collectInventoryMovements(movementKind, (query) => catalogRequest<InventoryMovement[]>('inventoryMovements', query))
      const bytes = inventoryWorkbook(items, movementKind)
      const url = URL.createObjectURL(new Blob([bytes], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
      const link = document.createElement('a')
      link.href = url; link.download = `${exportName}-${movementKind === 'RESTOCK' ? 'entradas' : 'salidas'}-${new Intl.DateTimeFormat('sv-SE', { timeZone: 'America/Bogota' }).format(new Date())}.xlsx`
      document.body.append(link); link.click(); link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 10000)
    } catch (failure) { setMovementExportError(failure instanceof Error ? failure.message : 'No se pudo exportar el historial.') }
    finally { setMovementExporting(false) }
  }

  async function save(input: ProductInput) {
    const product = await catalogRequest<Product>(editor?.product ? 'update' : 'create', { ...input, ...(editor?.product ? { id: editor.product.id } : {}) })
    setSearch(''); setCategory(''); setOpenedCategory(product.category)
    upsert(product)
    setEditor(null); setMessage('Producto guardado en el inventario.')
  }

  const unclassified = products.filter((product) => !categories.includes(product.category))
  const visibleMovements = movements?.filter((item) => item.kind === movementKind) ?? []
  const groups = [...categories.map((name, index) => ({ name, number: index + 1, products: products.filter((product) => product.category === name) })),
    ...(unclassified.length ? [{ name: 'Por clasificar', number: 0, products: unclassified }] : [])]
    .filter((group) => !category || group.name === category)
    .map((group) => ({ ...group, products: group.products.filter((product) => searchText(`${product.id} ${displayName(product.name)} ${product.category} ${packageLabel(product)}`).includes(searchText(search))).sort((a, b) => a.name.localeCompare(b.name, 'es')) }))
    .filter((group) => !search.trim() || group.products.length > 0)
  return <section className="catalog-page">
    <div className="catalog-heading"><div><p className="form-description">Controla los productos y las existencias de tu bar.</p><p className="catalog-count">{products.length} productos · {categories.length} categorías</p></div>
      <div className="button-row"><button className="secondary-button" disabled={loading} onClick={() => void reload()}>Actualizar</button><button className="secondary-button" onClick={async () => { setMovements([]); setMovementError(''); setMovementLoading(true); try { setMovements(await catalogRequest<InventoryMovement[]>('inventoryMovements')) } catch (failure) { setMovementError(failure instanceof Error ? failure.message : 'No se pudo cargar el historial.') } finally { setMovementLoading(false) } }}>Historial de inventario</button><button id="new-category-button" className="secondary-button" onClick={() => { setNewCategory(''); setCategoryError(''); setCategoryDialog(true) }}>+ Nueva categoría</button><button id="new-product" onClick={() => { setMessage(''); setEditor({ product: null }) }}>+ Nuevo producto</button></div></div>
    <div className="catalog-filters"><label>Buscar<input id="product-search" value={search} onChange={(event) => setSearch(event.target.value)} placeholder="ID, nombre o categoría" type="search" /></label>
      <label>Categoría<select value={category} onChange={(event) => setCategory(event.target.value)}><option value="">Todas las categorías</option>{categories.map((value, index) => <option key={value} value={value}>{index + 1}. {value}</option>)}{unclassified.length > 0 && <option>Por clasificar</option>}</select></label></div>
    {message && <p className="form-success" role="status">{message}</p>}
    {error && <p className="form-error" role="alert">{error}</p>}
    {loading ? <p className="catalog-empty" role="status">Cargando inventario…</p> : groups.length ? <>
      <p className="field-help">Despliega cada categoría para ver sus productos. Selecciona un nombre para editarlo.</p>
      <div className="inventory-groups">{groups.map((group) => <details className="inventory-group" key={group.name} data-category={group.name} open={openedCategory === group.name || Boolean(search.trim() || category)}>
        <summary><span>{group.number > 0 ? `${group.number}. ` : ''}{group.name}</span><span className="category-count">{group.products.length} {group.products.length === 1 ? 'producto' : 'productos'}</span></summary>
        <div className="category-toolbar">{group.number > 0 ? <><p className="field-help">{group.products.length ? `Productos de ${group.name}` : 'Todavía no hay productos en esta categoría.'}</p><div className="button-row">{!isFixedCategory(group.name) && <button type="button" className="secondary-button" onClick={() => { setCategoryError(''); setDeleteCategory(group.name) }}>Eliminar categoría</button>}<button type="button" className="secondary-button" data-action="add-category-product" onClick={() => { setMessage(''); setEditor({ product: null, category: group.name }) }}>+ Agregar producto</button></div></> : <p className="field-help">Selecciona cada producto y asígnale una categoría.</p>}</div>
        {group.products.length > 0 && <>
        <div className="inventory-scroll" role="region" aria-label={`Inventario de ${group.name}`} tabIndex={0}>
          <table className="inventory-table"><caption className="visually-hidden">Productos de {group.name}</caption>
            <thead><tr><th scope="col">ID</th><th scope="col">Nombre</th><th scope="col">Categoría</th><th scope="col" className="numeric-cell">Precio</th><th scope="col" className="numeric-cell">Cantidad vendida</th><th scope="col" className="numeric-cell">Cantidad restante</th></tr></thead>
            <tbody>{group.products.map((product) => <tr key={product.id} data-product-id={product.id}>
              <td className="inventory-id" title={product.id}>{product.id.slice(0, 8).toUpperCase()}</td>
              <td><div className="inventory-name-actions"><div><button type="button" className="product-name-button" data-action="edit" onClick={() => { setMessage(''); setEditor({ product }) }} aria-label={`Editar ${displayName(product.name)}`}>{displayName(product.name)}</button>{packageLabel(product) && <small className="product-package">{packageLabel(product)}</small>}{requiresVolume(product.category) && !product.volumeMl && <small className="product-package">Selecciona una presentación</small>}</div><button type="button" className="delete-product-button" data-action="delete" aria-label={`Eliminar ${displayName(product.name)}`} onClick={() => { setMessage(''); setDeleteError(''); setDeletion({ product, operation: crypto.randomUUID() }) }}>Eliminar</button></div></td>
              <td>{product.category || 'Por clasificar'}</td>
              <td className="numeric-cell inventory-price">{searchText(product.category) === 'micheladas' ? 'Al vender' : <>{product.unitPriceMinor !== null && <div>{money(product.unitPriceMinor)}{product.shotPriceMinor !== null && <small> / unidad</small>}</div>}{product.shotPriceMinor !== null && <div>{money(product.shotPriceMinor)}<small> / shot</small></div>}<button type="button" className="restock-button" data-action="edit-price" aria-label={`Editar precio de ${displayName(product.name)}`} onClick={() => { setMessage(''); setEditor({ product }) }}>Editar precio</button></>}</td>
              <td className="numeric-cell">{product.quantitySold.toLocaleString('es-CO')}</td>
              <td className={`numeric-cell ${searchText(product.category) === 'micheladas' ? '' : product.quantityRemaining === 0 ? 'stock-empty' : product.quantityRemaining < 15 ? 'stock-low' : ''}`}>{searchText(product.category) === 'micheladas' ? 'No aplica' : <><span data-quantity="remaining">{product.quantityRemaining.toLocaleString('es-CO')}</span>{product.quantityRemaining > 0 && product.quantityRemaining < 15 && <small className="stock-low-label">Stock bajo</small>}<button type="button" className="restock-button" data-action="restock" aria-label={`Agregar existencias de ${displayName(product.name)}`} onClick={() => { setMessage(''); setRestock(product) }}>+ Agregar existencias</button></>}</td>
            </tr>)}</tbody>
          </table>
        </div></>}
      </details>)}</div></>
      : <div className="catalog-empty"><span className="empty-icon" aria-hidden="true">▤</span><h2>{products.length ? 'No hay productos con estos filtros' : 'Tu inventario comienza aquí'}</h2><p>{products.length ? 'Prueba otro nombre o categoría.' : categories.length ? 'Agrega tu primer producto, su precio y la cantidad disponible.' : 'Crea una categoría para comenzar a agregar productos.'}</p>{!products.length && categories.length > 0 && <button onClick={() => setEditor({ product: null })}>Crear primer producto</button>}</div>}
    {editor && <ProductEditor product={editor.product} initialCategory={editor.category} categories={categories} onClose={() => setEditor(null)} onSave={save} />}
    {movements && <Modal title="Historial de inventario" busy={movementLoading || movementExporting} onClose={() => setMovements(null)}>
      <p className="form-description">Se muestran los últimos 200 movimientos en total. Los cambios manuales y las reservas de cuentas abiertas no aparecen aquí.</p>
      {movementLoading ? <p role="status">Cargando…</p> : movementError ? <p className="form-error" role="alert">{movementError}</p> : <>
        <div className="inventory-history-tabs" role="group" aria-label="Tipo de movimiento">
          <button type="button" disabled={movementExporting} aria-pressed={movementKind === 'RESTOCK'} onClick={() => { setMovementKind('RESTOCK'); setMovementExportError('') }}>Entradas</button>
          <button type="button" disabled={movementExporting} aria-pressed={movementKind === 'SALE'} onClick={() => { setMovementKind('SALE'); setMovementExportError('') }}>Salidas por ventas</button>
        </div>
        {visibleMovements.length ? <div className="inventory-history-list" role="region" aria-label={movementKind === 'RESTOCK' ? 'Entradas de inventario' : 'Salidas por ventas'} tabIndex={0}>{visibleMovements.map(item => <div className="inventory-history-row" key={item.id}><div><strong>{displayName(item.product)}</strong><small>{new Intl.DateTimeFormat('es-CO', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'America/Bogota' }).format(item.occurredAt)} · {item.actor ? displayName(item.actor) : 'Usuario no registrado'}</small></div><strong className="inventory-history-quantity">{item.kind === 'RESTOCK' ? '+' : '−'}{item.quantity.toLocaleString('es-CO')}</strong></div>)}</div> : <p className="field-help">{movementKind === 'RESTOCK' ? 'No hay entradas registradas.' : 'No hay salidas por ventas registradas.'}</p>}
      </>}
      {movementExportError && <p className="form-error" role="alert">{movementExportError}</p>}
      <footer className="dialog-actions">{!movementLoading && !movementError && <button type="button" className="secondary-button" disabled={movementExporting} onClick={() => void exportMovements()}>{movementExporting ? 'Preparando Excel…' : `Exportar ${movementKind === 'RESTOCK' ? 'entradas' : 'salidas'} a Excel`}</button>}<button type="button" onClick={() => setMovements(null)} disabled={movementLoading || movementExporting}>Cerrar</button></footer>
    </Modal>}
    {categoryDialog && <Modal title="Nueva categoría" busy={addingCategory} onClose={() => setCategoryDialog(false)}>
      <form className="access-form" onSubmit={async event => { event.preventDefault(); if (addingCategory) return; setAddingCategory(true); setCategoryError(''); try { const names = await catalogRequest<string[]>('createCategory', { name: newCategory }); setCategories(names); setNewCategory(''); setCategoryDialog(false); setMessage('Categoría creada.') } catch (failure) { setCategoryError(failure instanceof Error ? failure.message : 'No se pudo crear la categoría.') } finally { setAddingCategory(false) } }}>
        <label htmlFor="new-category">Nombre de la categoría</label><input id="new-category" value={newCategory} onChange={event => setNewCategory(event.target.value)} maxLength={60} required autoFocus />
        {categoryError && <p className="form-error" role="alert">{categoryError}</p>}
        <footer className="dialog-actions"><button type="button" className="secondary-button" disabled={addingCategory} onClick={() => setCategoryDialog(false)}>Cancelar</button><button type="submit" disabled={addingCategory}>Crear categoría</button></footer>
      </form>
    </Modal>}
    {deleteCategory && <Modal title="Eliminar categoría" busy={addingCategory} onClose={() => setDeleteCategory(null)}>
      <p>¿Eliminar la categoría <strong>{deleteCategory}</strong>?</p><p className="form-description">Solo se pueden eliminar categorías sin productos.</p>
      {categoryError && <p className="form-error" role="alert">{categoryError}</p>}
      <footer className="dialog-actions"><button className="secondary-button" disabled={addingCategory} onClick={() => setDeleteCategory(null)}>Cancelar</button><button className="danger-button" disabled={addingCategory} onClick={async () => { setAddingCategory(true); setCategoryError(''); try { setCategories(await catalogRequest<string[]>('deleteCategory', { name: deleteCategory })); if (category === deleteCategory) setCategory(''); setDeleteCategory(null); setMessage('Categoría eliminada.') } catch (failure) { setCategoryError(failure instanceof Error ? failure.message : 'No se pudo eliminar la categoría.') } finally { setAddingCategory(false) } }}>Eliminar categoría</button></footer>
    </Modal>}
    {restock && <RestockEditor product={restock} onClose={() => setRestock(null)} onSaved={(product) => { upsert(product); setRestock(null); setMessage('Existencias agregadas correctamente.') }} />}
    {deletion && <Modal title="Eliminar producto" busy={deleting} onClose={() => setDeletion(null)}>
      <p>¿Eliminar <strong>{displayName(deletion.product.name)}</strong> del inventario?</p>
      <p className="form-description">Dejará de aparecer en la lista. Su historial se conservará.</p>
      {deletion.product.quantityRemaining > 0 && <p>Este producto todavía tiene <strong>{deletion.product.quantityRemaining.toLocaleString('es-CO')} unidades restantes</strong>.</p>}
      {deleteError && <p className="form-error" role="alert">{deleteError}</p>}
      <footer className="dialog-actions"><button className="secondary-button" disabled={deleting} onClick={() => setDeletion(null)}>Cancelar</button><button id="confirm-product-delete" className="danger-button" disabled={deleting} onClick={() => void deleteProduct()}>{deleting ? 'Eliminando…' : 'Eliminar producto'}</button></footer>
    </Modal>}
  </section>
}
