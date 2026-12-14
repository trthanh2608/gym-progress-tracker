import { useEffect, useRef, useState } from 'react'
import { createNutritionLog } from '../services/api'
import { formatLocalCalendarDate } from '../utils/dashboardMetrics'
import { validateNutritionDraft } from '../utils/nutritionEdit'
import './NutritionForm.css'

const NUTRITION_CREATE_FIELDS = [
  { name: 'calories', label: 'Calories (kcal)', placeholder: 'e.g. 2100' },
  { name: 'protein', label: 'Protein (g)', placeholder: 'e.g. 120' },
  { name: 'carbs', label: 'Carbs (g)', placeholder: 'e.g. 250' },
  { name: 'fat', label: 'Fat (g)', placeholder: 'e.g. 70' },
]

function NutritionForm({ onNutritionAdded }) {
  const [values, setValues] = useState(() => ({
    calories: '',
    protein: '',
    carbs: '',
    fat: '',
    logDate: formatLocalCalendarDate(),
  }))
  const [fieldErrors, setFieldErrors] = useState({})
  const [submitting, setSubmitting] = useState(false)
  const [successMessage, setSuccessMessage] = useState(null)
  const [error, setError] = useState(null)
  const activeRequest = useRef(null)
  const mounted = useRef(true)

  useEffect(() => {
    mounted.current = true
    return () => {
      mounted.current = false
      activeRequest.current?.abort()
      activeRequest.current = null
    }
  }, [])

  function handleFieldChange(name, value) {
    setValues((previous) => ({ ...previous, [name]: value }))
    setFieldErrors((previous) => (previous[name] ? { ...previous, [name]: undefined } : previous))
    setError(null)
    setSuccessMessage(null)
  }

  const handleSubmit = async (e) => {
    e.preventDefault()

    if (activeRequest.current || submitting) {
      return
    }

    setError(null)
    setSuccessMessage(null)

    const validation = validateNutritionDraft(values)
    setFieldErrors(validation.errors)
    if (!validation.payload) {
      const firstInvalid = ['calories', 'protein', 'carbs', 'fat', 'logDate'].find(
        (name) => validation.errors[name],
      )
      if (firstInvalid) {
        e.currentTarget.elements.namedItem(firstInvalid)?.focus()
      }
      return
    }

    const controller = new AbortController()
    activeRequest.current = controller
    setSubmitting(true)
    let saved = false

    try {
      await createNutritionLog(validation.payload, { signal: controller.signal })
      if (controller.signal.aborted || !mounted.current) return
      saved = true
      setSuccessMessage('Nutrition log saved successfully!')
      setValues({
        calories: '',
        protein: '',
        carbs: '',
        fat: '',
        logDate: formatLocalCalendarDate(),
      })
      setFieldErrors({})
    } catch (err) {
      if (err?.name !== 'AbortError' && !controller.signal.aborted && mounted.current) {
        setError(err instanceof TypeError
          ? 'Cannot reach the server. Check your connection and try again.'
          : err.message || 'Failed to save nutrition log.')
      }
    } finally {
      if (activeRequest.current === controller) {
        activeRequest.current = null
      }
      if (mounted.current) {
        setSubmitting(false)
      }
    }

    if (saved && mounted.current && !controller.signal.aborted && typeof onNutritionAdded === 'function') {
      try {
        onNutritionAdded()
      } catch {
        if (mounted.current) {
          setSuccessMessage('Nutrition log saved, but the list could not refresh. Reload to view the latest entries.')
        }
      }
    }
  }

  return (
    <section className="card nutrition-form-card">
      <h2 className="form-title">Log Nutrition</h2>

      {successMessage && <p className="success-message" role="status">{successMessage}</p>}
      {error && <p className="error-message" role="alert">{error}</p>}

      <form onSubmit={handleSubmit} className="nutrition-form" noValidate aria-busy={submitting}>
        {NUTRITION_CREATE_FIELDS.map(({ name, label, placeholder }) => {
          const errorId = `${name}-error`
          return (
            <div className="form-group" key={name}>
              <label htmlFor={name} className="form-label">{label}</label>
              <input
                id={name}
                name={name}
                type="number"
                value={values[name]}
                onChange={(e) => handleFieldChange(name, e.target.value)}
                placeholder={placeholder}
                className="form-control"
                min="0"
                step="any"
                inputMode="decimal"
                disabled={submitting}
                aria-invalid={Boolean(fieldErrors[name])}
                aria-describedby={fieldErrors[name] ? errorId : undefined}
                required
              />
              {fieldErrors[name] && (
                <p id={errorId} className="field-error-message" role="alert">
                  {fieldErrors[name]}
                </p>
              )}
            </div>
          )
        })}

        <div className="form-group">
          <label htmlFor="logDate" className="form-label">Date</label>
          <input
            id="logDate"
            name="logDate"
            type="date"
            value={values.logDate}
            onChange={(e) => handleFieldChange('logDate', e.target.value)}
            className="form-control"
            disabled={submitting}
            aria-invalid={Boolean(fieldErrors.logDate)}
            aria-describedby={fieldErrors.logDate ? 'logDate-error' : undefined}
            required
          />
          {fieldErrors.logDate && (
            <p id="logDate-error" className="field-error-message" role="alert">
              {fieldErrors.logDate}
            </p>
          )}
        </div>

        <button type="submit" className="submit-button" disabled={submitting}>
          {submitting ? 'Saving...' : 'Save Nutrition'}
        </button>
      </form>
    </section>
  )
}

export default NutritionForm
