/**
 * Which branch the plan wizard opens on.
 *
 * The wizard serves two doors: create (no row) and edit (one draft row). Vue
 * binds `@click="openWizard"` with the DOM event as the first argument, so a
 * create click arrives as a truthy object whose `.id` is undefined — reading
 * it blindly turned the click into GET /plans/undefined (500, nothing on
 * screen). Only a positive finite id selects the edit branch; an event, a
 * stale shape or a blank value falls through to create.
 */
export function planWizardEditId(row: unknown): number | null {
  if (!row || typeof row !== 'object') return null
  const raw = (row as { id?: unknown }).id
  if (raw === null || raw === undefined || raw === '') return null
  const id = Number(raw)
  return Number.isFinite(id) && id > 0 ? id : null
}
