package com.galactique.gestionecole.schoolclasses.infrastructure.persistence;

public interface ClassroomOccupancyProjection {
	Object getClassroomId();
	Long getOccupiedSeats();
}
