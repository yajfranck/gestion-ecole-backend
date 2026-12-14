package com.galactique.gestionecole.enrollments.application;

import java.util.List;
import java.util.UUID;

/** Refus métier d'un lot de rattachement à une salle ; le lot entier est annulé. */
public class ClassroomAssignmentRejectedException extends RuntimeException {
	public enum Reason {
		NOT_ENROLLED_IN_CLASS, ENROLLED_IN_OTHER_CLASS, ASSIGNMENT_BLOCKING_FEE_UNPAID, CLASSROOM_CAPACITY_EXCEEDED
	}

	/** {@code blockingFees} est null quand l'appelant n'a pas le droit de lire les frais. */
	public record BlockedStudent(UUID studentId, List<ClassroomAssignmentPaymentGateway.BlockingFee> blockingFees) {
	}

	private final Reason reason;
	private final List<UUID> studentIds;
	private final List<BlockedStudent> blockedStudents;
	private final Long remainingSeats;
	private final Integer requestedCount;

	private ClassroomAssignmentRejectedException(Reason reason, String message, List<UUID> studentIds,
		List<BlockedStudent> blockedStudents, Long remainingSeats, Integer requestedCount) {
		super(message);
		this.reason = reason;
		this.studentIds = studentIds == null ? null : List.copyOf(studentIds);
		this.blockedStudents = blockedStudents == null ? null : List.copyOf(blockedStudents);
		this.remainingSeats = remainingSeats;
		this.requestedCount = requestedCount;
	}

	public static ClassroomAssignmentRejectedException notEnrolled(List<UUID> studentIds) {
		return new ClassroomAssignmentRejectedException(Reason.NOT_ENROLLED_IN_CLASS,
			"Some students have no active enrollment for this academic year", studentIds, null, null, null);
	}

	public static ClassroomAssignmentRejectedException enrolledInOtherClass(List<UUID> studentIds) {
		return new ClassroomAssignmentRejectedException(Reason.ENROLLED_IN_OTHER_CLASS,
			"Some students are enrolled in another class; changing class is not supported", studentIds, null, null, null);
	}

	public static ClassroomAssignmentRejectedException blockingFeeUnpaid(List<BlockedStudent> students) {
		return new ClassroomAssignmentRejectedException(Reason.ASSIGNMENT_BLOCKING_FEE_UNPAID,
			"Some students still owe a blocking fee", null, students, null, null);
	}

	public static ClassroomAssignmentRejectedException capacityExceeded(long remainingSeats, int requestedCount) {
		return new ClassroomAssignmentRejectedException(Reason.CLASSROOM_CAPACITY_EXCEEDED,
			"The classroom does not have enough free seats", null, null, remainingSeats, requestedCount);
	}

	public Reason reason() { return reason; }
	public List<UUID> studentIds() { return studentIds; }
	public List<BlockedStudent> blockedStudents() { return blockedStudents; }
	public Long remainingSeats() { return remainingSeats; }
	public Integer requestedCount() { return requestedCount; }
}
