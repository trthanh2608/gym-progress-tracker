import LogEntryDialog from './LogEntryDialog'
import { createExerciseSet, deleteExerciseSet, updateExerciseSet } from '../services/api'
import { exerciseSetFields, validateExerciseSetDraft } from '../utils/workoutValidation'

export default function WorkoutSetDialog({ workout, set, mode, isLastSet, onDismiss, onSuccess }) {
  const deleting = mode === 'delete'
  const adding = mode === 'add'
  const dateLabel = workout.workoutDate ?? 'Date unavailable'
  const summary = `${workout.exerciseName} · ${dateLabel}`

  let title = 'Add set'
  let description = summary
  let submitLabel = 'Add Set'
  let submittingLabel = 'Adding…'
  if (mode === 'edit') {
    title = `Edit Set ${set.setNumber}`
    submitLabel = 'Save Set'
    submittingLabel = 'Saving…'
  } else if (deleting) {
    title = `Delete Set ${set.setNumber}?`
    description = `${summary} — ${set.weight} kg × ${set.reps} reps`
    submitLabel = 'Confirm Delete'
    submittingLabel = 'Deleting…'
  }

  const initialDraft = adding
    ? { weight: '', reps: '' }
    : {
        weight: set?.weight !== undefined && set?.weight !== null ? String(set.weight) : '',
        reps: set?.reps !== undefined && set?.reps !== null ? String(set.reps) : '',
      }

  return (
    <LogEntryDialog
      className="workout-set-dialog"
      mode={mode}
      title={title}
      description={description}
      submitLabel={submitLabel}
      submittingLabel={submittingLabel}
      editor={deleting ? undefined : {
        fields: exerciseSetFields,
        initialDraft,
        validate: validateExerciseSetDraft,
        legend: 'Set details',
      }}
      mutate={(payload, options) => {
        if (deleting) {
          return deleteExerciseSet(set.id, options)
        }
        if (adding) {
          return createExerciseSet({
            workoutLogId: workout.id,
            weight: payload.weight,
            reps: payload.reps,
          }, options)
        }
        return updateExerciseSet(set.id, {
          weight: payload.weight,
          reps: payload.reps,
          setNumber: set.setNumber ?? 1,
        }, options)
      }}
      onDismiss={onDismiss}
      onSuccess={onSuccess}
    >
      {deleting && isLastSet && (
        <p className="log-dialog-note">
          This workout will remain in Workout History with no sets recorded yet.
        </p>
      )}
    </LogEntryDialog>
  )
}
