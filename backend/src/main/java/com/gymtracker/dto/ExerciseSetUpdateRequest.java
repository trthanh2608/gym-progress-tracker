package com.gymtracker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/** Only these fields can change after a set has been created. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExerciseSetUpdateRequest(
        @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer setNumber,
        Double weight,
        @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer reps) { }
