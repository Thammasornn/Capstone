import { beforeAll, describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { HttpResponse, http } from 'msw'
import { server } from '@/mocks/node'
import { apiPath } from '@/mocks/handlers'
import ManualAttendanceDialog from '@/entities/attendance/components/ManualAttendanceDialog.vue'
import LiveStudentList from '@/features/room-monitor/components/LiveStudentList.vue'
import { applyManualResult } from '@/features/room-monitor/roster-update'

const CHECKED_IN = {
  studentId: 'st1',
  studentCode: '66130500013',
  studentName: 'จักรพงษ์ สุขสมบรูณ์',
  status: 'on_time',
  checkInTime: '2026-11-29T09:05:00',
  source: 'camera',
}
const NOT_YET_ROW = { ...CHECKED_IN, status: 'absent', checkInTime: null, source: null }

beforeAll(() => {
  // jsdom ไม่มี <dialog>.showModal / close
  HTMLDialogElement.prototype.showModal ??= function () {
    this.open = true
  }
  HTMLDialogElement.prototype.close ??= function () {
    this.open = false
  }
})

async function openDialog(props) {
  const w = mount(ManualAttendanceDialog, {
    props: { sessionId: 'sess1', sessionDate: '2026-11-29', open: false, ...props },
    attachTo: document.body,
  })
  await w.setProps({ open: true })
  await flushPromises()
  return w
}
const optionTexts = (w) => w.findAll('select option').map((o) => o.text())

describe('เช็คชื่อด้วยมือ — ตัวเลือก "ยังไม่เข้า"', () => {
  it('แสดงเฉพาะเมื่อ allowNotYet (Room Live ระหว่างช่วงเช็คชื่อ) และคนนั้นมีผลอยู่แล้ว', async () => {
    const report = await openDialog({ student: CHECKED_IN }) // Session Report ไม่ส่ง allowNotYet
    expect(optionTexts(report)).not.toContain('ยังไม่เข้า')
    report.unmount()

    const live = await openDialog({ student: CHECKED_IN, allowNotYet: true })
    expect(optionTexts(live)).toContain('ยังไม่เข้า')
    live.unmount()

    const noResult = await openDialog({ student: NOT_YET_ROW, allowNotYet: true })
    expect(optionTexts(noResult)).not.toContain('ยังไม่เข้า')
    expect(noResult.find('select').element.value).toBe('on_time') // ค่าเริ่มต้นเดิม
    noResult.unmount()
  })

  it('เลือก "ยังไม่เข้า": ซ่อนช่องเวลา · บังคับเหตุผล · ส่ง DELETE พร้อมเหตุผล → emit ผลแบบยังไม่เข้า', async () => {
    const calls = []
    server.use(
      http.delete(apiPath('/class-sessions/sess1/attendance/st1'), async ({ request }) => {
        calls.push(await request.json())
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const w = await openDialog({ student: CHECKED_IN, allowNotYet: true })
    await w.find('select').setValue('not_yet')
    expect(w.find('input[type="time"]').exists()).toBe(false)
    expect(w.text()).toContain('ลบผลเช็คชื่อเดิม กล้องจะเช็คชื่อคนนี้ได้อีก')

    await w.find('form').trigger('submit')
    await flushPromises()
    expect(w.text()).toContain('กรุณาระบุเหตุผล')
    expect(calls).toHaveLength(0)

    await w.find('textarea').setValue('กล้องจับผิดคน')
    await w.find('form').trigger('submit')
    await flushPromises()
    expect(calls).toEqual([{ reason: 'กล้องจับผิดคน' }])
    const [result] = w.emitted('saved')[0]
    expect(result).toMatchObject({
      studentId: 'st1',
      status: 'absent',
      source: null,
      cleared: true,
    })
    w.unmount()
  })

  it('409 (ปิดเช็คชื่อแล้ว) → แสดงข้อความจาก backend ใน dialog', async () => {
    server.use(
      http.delete(apiPath('/class-sessions/sess1/attendance/st1'), () =>
        HttpResponse.json(
          { status: 409, message: "ปิดเช็คชื่อแล้ว ใช้สถานะ 'ขาด' แทน" },
          { status: 409 },
        ),
      ),
    )
    const w = await openDialog({ student: CHECKED_IN, allowNotYet: true })
    await w.find('select').setValue('not_yet')
    await w.find('textarea').setValue('ทดสอบ')
    await w.find('form').trigger('submit')
    await flushPromises()
    expect(w.find('[role="alert"]').text()).toBe("ปิดเช็คชื่อแล้ว ใช้สถานะ 'ขาด' แทน")
    expect(w.emitted('saved')).toBeUndefined()
    w.unmount()
  })

  it('แถวในรายชื่อสดกลายเป็น "ยังไม่เข้า" ทันทีหลังสำเร็จ', () => {
    const rows = applyManualResult([{ ...CHECKED_IN, importedFrom: 'teams' }], {
      studentId: 'st1',
      status: 'absent',
      source: null,
      checkInTime: null,
      cleared: true,
    })
    expect(rows[0]).toMatchObject({
      status: 'absent',
      source: null,
      checkInTime: null,
      importedFrom: null,
    })
    const list = mount(LiveStudentList, { props: { rows } })
    expect(list.text()).toContain('ยังไม่เข้า')
  })
})
