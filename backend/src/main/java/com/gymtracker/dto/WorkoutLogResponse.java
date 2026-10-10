package com.gymtracker.dto;

import com.gymtracker.model.ExerciseSet;
import com.gymtracker.model.WorkoutLog;

public class WorkoutLogResponse extends WorkoutResponse {

    public WorkoutLogResponse() {
        super();
    }

    public WorkoutLogResponse(WorkoutLog workoutLog, ExerciseSet exerciseSet) {
        super(workoutLog, exerciseSet);
    }
}
