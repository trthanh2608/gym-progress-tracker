import LogEntryDialog from './LogEntryDialog'
import { deleteNutritionLog, updateNutritionLog } from '../services/api'
import { nutritionDraft, nutritionFields, validateNutritionDraft } from '../utils/nutritionEdit'
import { nutritionLabels } from '../utils/logMeasurements'

export default function NutritionEntryDialog({ entry, mode, onDismiss, onSuccess }) {
  const deleting = mode === 'delete'
  const description = deleting
    ? (entry.logDate ? 'Delete the nutrition entry for ' + entry.logDate + '?' : 'Delete this undated nutrition entry?')
    : (entry.logDate ? 'Update the nutrition entry for ' + entry.logDate + '.' : 'Update this nutrition entry.')

  return (
    <LogEntryDialog className="nutrition-entry-dialog" mode={mode}
      title={deleting ? 'Delete nutrition entry?' : 'Edit nutrition entry'} description={description}
      editor={{ fields: nutritionFields, initialDraft: nutritionDraft(entry), validate: validateNutritionDraft,
        legend: 'Nutrition details' }}
      mutate={(payload, options) => deleting
        ? deleteNutritionLog(entry.id, options)
        : updateNutritionLog(entry.id, payload, options)}
      onDismiss={onDismiss} onSuccess={onSuccess}>
      <div className="nutrition-values">
        {nutritionLabels(entry).map(label => <span key={label}>{label}</span>)}
      </div>
    </LogEntryDialog>
  )
}
