import { useId, useLayoutEffect, useRef, useState } from 'react'
import { deleteNutritionLog, updateNutritionLog } from '../services/api'
import { nutritionDraft, nutritionFields, validateNutritionDraft } from '../utils/nutritionEdit'
import { nutritionLabels } from '../utils/logMeasurements'

export default function NutritionEntryDialog({ entry, mode, onDismiss, onSuccess }) {
  const dialogRef = useRef(null)
  const activeRequest = useRef(null)
  const headingId = useId()
  const descriptionId = useId()
  const [draft, setDraft] = useState(() => nutritionDraft(entry))
  const [errors, setErrors] = useState({})
  const [requestError, setRequestError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const deleting = mode === 'delete'

  useLayoutEffect(() => {
    const dialog = dialogRef.current
    dialog.showModal()
    return () => {
      activeRequest.current?.abort()
      if (dialog.open) dialog.close()
    }
  }, [])

  function dismiss() {
    if (activeRequest.current) return
    dialogRef.current.close()
    onDismiss()
  }

  function handleCancel(event) {
    event.preventDefault()
    dismiss()
  }

  function handleChange({ target: { name, value } }) {
    setDraft(previous => ({ ...previous, [name]: value }))
    setErrors(previous => ({ ...previous, [name]: undefined }))
    setRequestError('')
  }

  async function handleSubmit(event) {
    event.preventDefault()
    if (activeRequest.current) return

    let payload
    if (!deleting) {
      const validation = validateNutritionDraft(draft)
      setErrors(validation.errors)
      if (!validation.payload) {
        setRequestError('')
        event.currentTarget.elements.namedItem(Object.keys(validation.errors)[0])?.focus()
        return
      }
      payload = validation.payload
    }

    const controller = new AbortController()
    activeRequest.current = controller
    setSubmitting(true)
    setRequestError('')
    try {
      if (deleting) await deleteNutritionLog(entry.id, { signal: controller.signal })
      else await updateNutritionLog(entry.id, payload, { signal: controller.signal })
      if (controller.signal.aborted) return
      dialogRef.current.close()
      onSuccess()
    } catch (error) {
      if (!controller.signal.aborted && error.name !== 'AbortError') {
        setRequestError(error instanceof TypeError ? 'Could not reach the server. Please try again.' : error.message)
      }
    } finally {
      activeRequest.current = null
      if (!controller.signal.aborted) setSubmitting(false)
    }
  }

  return (
    <dialog ref={dialogRef} className="nutrition-entry-dialog" aria-labelledby={headingId}
      aria-describedby={descriptionId} onCancel={handleCancel}>
      <h2 id={headingId}>{deleting ? 'Delete nutrition entry?' : 'Edit nutrition entry'}</h2>
      <p id={descriptionId} className="nutrition-dialog-description">
        {deleting
          ? (entry.logDate ? 'Delete the nutrition entry for ' + entry.logDate + '?' : 'Delete this undated nutrition entry?')
          : (entry.logDate ? 'Update the nutrition entry for ' + entry.logDate + '.' : 'Update this nutrition entry.')}
      </p>
      <form onSubmit={handleSubmit} noValidate aria-busy={submitting}>
        {deleting ? (
          <div className="nutrition-values">
            {nutritionLabels(entry).map(label => <span key={label}>{label}</span>)}
          </div>
        ) : (
          <fieldset className="nutrition-edit-fields" disabled={submitting}>
            <legend className="auth-sr-only">Nutrition details</legend>
            {nutritionFields.map(({ name, label, type }) => {
              const inputId = headingId + '-' + name
              const errorId = inputId + '-error'
              return (
                <div className="nutrition-edit-field" key={name}>
                  <label htmlFor={inputId}>{label}</label>
                  <input id={inputId} name={name} type={type} value={draft[name]} onChange={handleChange} required
                    min={type === 'number' ? '0' : undefined} step={type === 'number' ? 'any' : undefined}
                    inputMode={type === 'number' ? 'decimal' : undefined}
                    aria-invalid={Boolean(errors[name])} aria-describedby={errors[name] ? errorId : undefined} />
                  {errors[name] && <p id={errorId} className="nutrition-field-error" role="alert">{errors[name]}</p>}
                </div>
              )
            })}
          </fieldset>
        )}
        {requestError && <p className="error-message" role="alert">{requestError}</p>}
        {submitting && <p className="auth-sr-only" role="status">{deleting ? 'Deleting entry…' : 'Saving entry…'}</p>}
        <div className="nutrition-entry-actions">
          <button type="button" className="nutrition-action" onClick={dismiss} disabled={submitting}>Cancel</button>
          <button type="submit" className={deleting ? 'nutrition-action nutrition-action--danger' : 'nutrition-action nutrition-action--save'}
            disabled={submitting}>
            {deleting ? (submitting ? 'Deleting…' : 'Confirm Delete') : (submitting ? 'Saving…' : 'Save')}
          </button>
        </div>
      </form>
    </dialog>
  )
}
