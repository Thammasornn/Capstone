package com.faculty.attendance.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.faculty.attendance.attendance.AttendanceDtos.ClearAttendanceResponse;
import com.faculty.attendance.attendance.AttendanceRepository.RecordRow;
import com.faculty.attendance.attendance.AttendanceRepository.SessionCtx;
import com.faculty.attendance.attendance.AttendanceRepository.StudentRow;
import com.faculty.attendance.audit.AuditLogRepository;
import com.faculty.attendance.auth.AccessService;
import com.faculty.attendance.auth.CurrentUser;
import com.faculty.attendance.common.Times;
import com.faculty.attendance.room.RoomDtos.CheckInEvent;
import com.faculty.attendance.room.RoomEventHub;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** DELETE .../attendance/{studentId} — ปรับกลับเป็น "ยังไม่เข้า" (repository เป็น mock) */
class AttendanceClearTest {

    private final UUID sessionId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();
    private final UUID roomId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    private AttendanceRepository repo;
    private AuditLogRepository audit;
    private RoomEventHub hub;
    private AttendanceService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        repo = mock(AttendanceRepository.class);
        audit = mock(AuditLogRepository.class);
        hub = mock(RoomEventHub.class);
        AccessService access = mock(AccessService.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> ((TransactionCallback<Object>) inv.getArgument(0)).doInTransaction(null));
        when(access.user()).thenReturn(new CurrentUser(UUID.randomUUID(), "lecturer", null, UUID.randomUUID()));
        when(repo.enrolledStudent(sectionId, studentId))
                .thenReturn(Optional.of(new StudentRow(studentId, "66130500013", "ทดสอบ หนึ่ง")));
        service = new AttendanceService(repo, access, audit, hub, tx, JsonMapper.builder().build());
    }

    /** คาบวันนี้ 00:00–23:59 · closes = เวลาปิดเช็คชื่อ */
    private void session(String status, LocalTime closes) {
        when(repo.findSession(sessionId)).thenReturn(Optional.of(new SessionCtx(sessionId, sectionId, roomId,
                Times.now().toLocalDate(), LocalTime.MIN, LocalTime.of(23, 59), LocalTime.MIN, closes, LocalTime.MIN,
                LocalTime.MIN, status, true, true)));
    }

    private RecordRow cameraRow() {
        return new RecordRow(UUID.randomUUID(), "on_time", OffsetDateTime.now(), OffsetDateTime.now(), "camera",
                new BigDecimal("0.9"), null, null);
    }

    @Test
    void clearsWhileCheckInOpenWritesAuditAndSse() {
        session("in_progress", LocalTime.of(23, 58));
        when(repo.findRecordForUpdate(sessionId, studentId)).thenReturn(Optional.of(cameraRow()));

        ClearAttendanceResponse r = service.clear(sessionId, studentId, "  กล้องจับผิดคน ", "127.0.0.1");

        assertThat(r.cleared()).isTrue();
        assertThat(r.previous().source()).isEqualTo("camera");
        verify(repo).deleteRecord(sessionId, studentId);
        verify(audit).log(any(), eq("attendance.clear"), eq("attendance_record"), any(), anyString(),
                eq("{\"status\":null,\"reason\":\"กล้องจับผิดคน\"}"), eq("127.0.0.1"));
        ArgumentCaptor<Object> ev = ArgumentCaptor.forClass(Object.class);
        verify(hub).publish(eq(roomId), eq("check_in"), ev.capture());
        CheckInEvent e = (CheckInEvent) ev.getValue();
        assertThat(e.status()).isEqualTo("absent");
        assertThat(e.source()).isNull();
        assertThat(e.checkInTime()).isNull();
    }

    @Test
    void conflictAfterCheckInClosed() {
        session("in_progress", LocalTime.MIN);   // ปิดเช็คชื่อไปแล้วตั้งแต่ 00:00
        assertThatThrownBy(() -> service.clear(sessionId, studentId, "x", "127.0.0.1"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("ปิดเช็คชื่อแล้ว");
        verify(repo, never()).deleteRecord(any(), any());
    }

    @Test
    void conflictWhenSessionCompleted() {
        session("completed", LocalTime.of(23, 58));
        assertThatThrownBy(() -> service.clear(sessionId, studentId, "x", "127.0.0.1"))
                .hasMessageContaining("ปิดเช็คชื่อแล้ว");
    }

    @Test
    void noRowIsNotAnError() {
        session("in_progress", LocalTime.of(23, 58));
        when(repo.findRecordForUpdate(sessionId, studentId)).thenReturn(Optional.empty());

        ClearAttendanceResponse r = service.clear(sessionId, studentId, "x", "127.0.0.1");

        assertThat(r.cleared()).isFalse();
        assertThat(r.previous()).isNull();
        verify(repo, never()).deleteRecord(any(), any());
        verify(audit, never()).log(any(), any(), any(), any(), any(), any(), any());
        verify(hub, never()).publish(any(), any(), any());
    }

    @Test
    void reasonIsRequired() {
        session("in_progress", LocalTime.of(23, 58));
        assertThatThrownBy(() -> service.clear(sessionId, studentId, "  ", "127.0.0.1"))
                .hasMessageContaining("กรุณาระบุเหตุผล");
    }
}
