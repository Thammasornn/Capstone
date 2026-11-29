/**
 * อัปเดตแถวในรายชื่อสดหลังเช็คชื่อด้วยมือ (B8) / "ยังไม่เข้า" (ลบผล)
 * cleared → status absent + ไม่มี source / เวลา / importedFrom = แสดงเป็น "ยังไม่เข้า" ทันที (ไม่ต้องรอ SSE)
 * @param {any[]} rows
 * @param {{ studentId: string, status: string, checkInTime: string | null, source: string | null, cleared?: boolean }} result
 */
export function applyManualResult(rows, result) {
  return rows.map((r) =>
    r.studentId === result.studentId
      ? {
          ...r,
          status: result.status,
          checkInTime: result.checkInTime,
          source: result.source,
          ...(result.cleared ? { importedFrom: null } : {}),
        }
      : r,
  )
}
