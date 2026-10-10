import { useState } from 'react'
import { createNutritionLog } from '../services/api'

function NutritionForm({ onNutritionAdded }) {
  const [calories, setCalories] = useState('')
  const [protein, setProtein] = useState('')
  const [carbs, setCarbs] = useState('')
  const [fat, setFat] = useState('')
  const [logDate, setLogDate] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [successMessage, setSuccessMessage] = useState(null)
  const [error, setError] = useState(null)

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (submitting) return
    setSubmitting(true)
    setError(null)
    setSuccessMessage(null)
    try {
      const payload = {
        calories: parseFloat(calories),
        protein: parseFloat(protein),
        carbs: parseFloat(carbs),
        fat: parseFloat(fat),
        logDate,
      }
      await createNutritionLog(payload)
      setSuccessMessage('Nutrition log saved successfully!')
      // reset fields
      setCalories('')
      setProtein('')
      setCarbs('')
      setFat('')
      setLogDate('')
      if (typeof onNutritionAdded === 'function') {
        onNutritionAdded()
      }
    } catch (err) {
      setError(err.message || 'Failed to save nutrition log.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="card nutrition-form-card">
      <h2 className="form-title">Log Nutrition</h2>
      {successMessage && <p className="success-message">{successMessage}</p>}
      {error && <p className="error-message">{error}</p>}
      <form onSubmit={handleSubmit} className="nutrition-form">
        <div className="form-group">
          <label htmlFor="calories" className="form-label">Calories (kcal)</label>
          <input id="calories" type="number" value={calories} onChange={(e) => setCalories(e.target.value)} placeholder="e.g. 2100" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="protein" className="form-label">Protein (g)</label>
          <input id="protein" type="number" value={protein} onChange={(e) => setProtein(e.target.value)} placeholder="e.g. 120" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="carbs" className="form-label">Carbs (g)</label>
          <input id="carbs" type="number" value={carbs} onChange={(e) => setCarbs(e.target.value)} placeholder="e.g. 250" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="fat" className="form-label">Fat (g)</label>
          <input id="fat" type="number" value={fat} onChange={(e) => setFat(e.target.value)} placeholder="e.g. 70" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="logDate" className="form-label">Date</label>
          <input id="logDate" type="date" value={logDate} onChange={(e) => setLogDate(e.target.value)} className="form-control" disabled={submitting} required />
        </div>
        <button type="submit" className="submit-button" disabled={submitting}>
          {submitting ? 'Saving...' : 'Save Nutrition'}
        </button>
      </form>
      <style>{`
        .nutrition-form-card { margin-top: 36px; text-align: left; }
        .form-title { font-size: 22px; font-weight: 600; margin: 0 0 20px; color: var(--text-h); }
        .success-message { font-size: 15px; color: #10b981; background: rgba(16,185,129,0.1); border: 1px solid rgba(16,185,129,0.3); border-radius: 8px; padding: 12px 16px; margin-bottom: 16px; }
        .nutrition-form { display: flex; flex-direction: column; gap: 16px; margin-top: 16px; }
        .form-group { display: flex; flex-direction: column; gap: 6px; }
        .form-label { font-size: 14px; font-weight: 500; color: var(--text-h); }
        .form-control { padding: 10px 12px; font-size: 15px; font-family: inherit; color: var(--text-h); background-color: var(--bg); border: 1px solid var(--border); border-radius: 8px; outline: none; box-sizing: border-box; transition: border-color 0.2s ease, box-shadow 0.2s ease; }
        .form-control:focus { border-color: var(--accent); box-shadow: 0 0 0 3px var(--accent-bg); }
        .form-control:disabled { opacity: 0.7; cursor: not-allowed; }
        .submit-button { margin-top: 8px; padding: 12px 20px; font-size: 15px; font-weight: 600; color: #fff; background-color: var(--accent); border: none; border-radius: 8px; cursor: pointer; transition: opacity 0.2s ease, transform 0.1s ease; }
        .submit-button:hover:not(:disabled) { opacity: 0.9; }
        .submit-button:active:not(:disabled) { transform: scale(0.98); }
        .submit-button:disabled { opacity: 0.6; cursor: not-allowed; transform: none; }
      `}</style>
    </section>
  )
}

export default NutritionForm
