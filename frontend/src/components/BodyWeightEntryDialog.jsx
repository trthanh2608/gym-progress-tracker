import LogEntryDialog from './LogEntryDialog'
import { deleteBodyWeightLog, updateBodyWeightLog } from '../services/api'
import { bodyWeightDraft, bodyWeightFields, validateBodyWeightDraft } from '../utils/bodyWeightEdit'
import { bodyWeightLabel } from '../utils/logMeasurements'

export default function BodyWeightEntryDialog({ entry, mode, onDismiss, onSuccess }) {
  const deleting = mode === 'delete'
  const date = entry.logDate ?? 'Date unavailable'

  return (
    <LogEntryDialog className="body-weight-entry-dialog" mode={mode}
      title={deleting ? 'Delete body weight measurement?' : 'Edit body weight measurement'}
      description={deleting ? `${date} · ${bodyWeightLabel(entry.weight)}` : undefined}
      editor={{ fields: bodyWeightFields, initialDraft: bodyWeightDraft(entry), validate: validateBodyWeightDraft,
        legend: 'Measurement details' }}
      mutate={(payload, options) => deleting
        ? deleteBodyWeightLog(entry.id, options)
        : updateBodyWeightLog(entry.id, payload, options)}
      onDismiss={onDismiss} onSuccess={onSuccess} />
  )
}
