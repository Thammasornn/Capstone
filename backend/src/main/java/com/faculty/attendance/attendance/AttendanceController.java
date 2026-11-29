package com.faculty.attendance.attendance;

import com.faculty.attendance.attendance.AttendanceDtos.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/class-sessions/{sessionId}/attendance")
public class AttendanceController {

    private final AttendanceService service;

    public AttendanceController(AttendanceService service) {
        this.service = service;
    }

    /** B8 อาจารย์เช็คชื่อด้วยมือ: admin / อาจารย์ที่สอนคาบนั้น · บันทึก audit_logs ทุกครั้ง */
    @PutMapping("/{studentId}")
    public ManualAttendanceResponse setManual(@PathVariable UUID sessionId, @PathVariable UUID studentId,
                                              @RequestBody(required = false) ManualAttendanceRequest body,
                                              HttpServletRequest request) {
        return service.setManual(sessionId, studentId, body, request.getRemoteAddr());
    }

    /** ปรับกลับเป็น "ยังไม่เข้า" (ลบผลเช็คชื่อ) · reason ใน body หรือ query ?reason= · คาบกำลังเรียน + ยังไม่ปิดเช็คชื่อ */
    @DeleteMapping("/{studentId}")
    public ClearAttendanceResponse clear(@PathVariable UUID sessionId, @PathVariable UUID studentId,
                                         @RequestBody(required = false) ClearAttendanceRequest body,
                                         @RequestParam(value = "reason", required = false) String reasonParam,
                                         HttpServletRequest request) {
        String reason = body != null && body.reason() != null ? body.reason() : reasonParam;
        return service.clear(sessionId, studentId, reason, request.getRemoteAddr());
    }
}
