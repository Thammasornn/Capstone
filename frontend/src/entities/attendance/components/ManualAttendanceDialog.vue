<script setup>
/**
 * B8 อาจารย์เช็คชื่อด้วยมือ — ใช้ทั้ง Room Live และ Session Report
 * v-model:open · student = { studentId, studentCode, studentName, status, checkInTime }
 * emit saved(ผลจาก API) หลังบันทึกสำเร็จ · Backend บังคับเหตุผล และบันทึก audit_logs
 * allowNotYet (Room Live · คาบกำลังเรียน · ยังไม่ปิดเช็คชื่อ): ตัวเลือก "ยังไม่เข้า" = ลบผลเดิม (DELETE)
 *   ให้กล้องเช็คชื่อได้อีก · แสดงเฉพาะคนที่มีผลแล้ว · emit saved({ studentId, status: 'absent', source: null, checkInTime: null, cleared: true })
 *   'not_yet' เป็นค่าในฟอร์มเท่านั้น ไม่ใช่สถานะจาก API (ไม่อยู่ใน ATTENDANCE_STATUS)
 */
import { computed, ref, watch } from 'vue'
import BaseDialog from '@/shared/components/BaseDialog.vue'
import BaseButton from '@/shared/components/BaseButton.vue'
import BaseSelect from '@/shared/components/BaseSelect.vue'
import TextField from '@/shared/components/TextField.vue'
import { normalizeError } from '@/shared/api/errors'
import { clearAttendance, setManualAttendance } from '../api'
import { ATTENDANCE_STATUS, ATTENDANCE_STATUS_ORDER } from '../status'

const props = defineProps({
  sessionId: { type: String, required: true },
  /** วันที่ของคาบ "2026-11-16" ใช้ประกอบเวลาเช็คชื่อ */
  sessionDate: { type: String, required: true },
  student: { type: Object, default: null },
  /** แสดงตัวเลือก "ยังไม่เข้า" (Room Live ระหว่างช่วงเช็คชื่อเท่านั้น) */
  allowNotYet: { type: Boolean, default: false },
})
const NOT_YET = 'not_yet'
const emit = defineEmits(['saved'])
const open = defineModel('open', { type: Boolean, default: false })

const status = ref('on_time')
const time = ref('')
const reason = ref('')
const saving = ref(false)
const error = ref('')

/** มีผลเช็คชื่ออยู่แล้ว (มี source) — "ยังไม่เข้า" ใช้ได้เฉพาะคนกลุ่มนี้ */
const hasResult = computed(() => Boolean(props.student?.source))
const statusOptions = computed(() => [
  ...ATTENDANCE_STATUS_ORDER.map((s) => ({ value: s, label: ATTENDANCE_STATUS[s].label })),
  ...(props.allowNotYet && hasResult.value ? [{ value: NOT_YET, label: 'ยังไม่เข้า' }] : []),
])

watch(open, (value) => {
  if (!value || !props.student) return
  status.value = props.student.status === 'absent' ? 'on_time' : props.student.status
  time.value = props.student.checkInTime?.slice(11, 16) ?? ''
  reason.value = ''
  error.value = ''
})

const needsTime = computed(() => status.value !== 'absent' && status.value !== NOT_YET)

async function save() {
  if (!reason.value.trim()) {
    error.value = 'กรุณาระบุเหตุผล'
    return
  }
  saving.value = true
  error.value = ''
  try {
    if (status.value === NOT_YET) {
      await clearAttendance(props.sessionId, props.student.studentId, reason.value.trim())
      emit('saved', {
        studentId: props.student.studentId,
        status: 'absent',
        source: null,
        checkInTime: null,
        cleared: true,
      })
      open.value = false
      return
    }
    const result = await setManualAttendance(props.sessionId, props.student.studentId, {
      status: status.value,
      reason: reason.value.trim(),
      checkInTime: needsTime.value && time.value ? `${props.sessionDate}T${time.value}:00` : null,
    })
    emit('saved', result)
    open.value = false
  } catch (e) {
    error.value = normalizeError(e).message || 'บันทึกไม่สำเร็จ'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseDialog
    v-model:open="open"
    title="เช็คชื่อด้วยมือ"
    :description="student ? `${student.studentCode} ${student.studentName}` : ''"
  >
    <form id="manual-attendance-form" class="flex flex-col gap-4" @submit.prevent="save">
      <BaseSelect v-model="status" label="สถานะ" :options="statusOptions" />
      <p v-if="status === NOT_YET" class="-mt-2 text-xs text-muted">
        ลบผลเช็คชื่อเดิม กล้องจะเช็คชื่อคนนี้ได้อีก
      </p>
      <TextField
        v-if="needsTime"
        v-model="time"
        type="time"
        label="เวลาเข้าเรียน"
        hint="เว้นว่าง = ใช้เวลาเดิม หรือเวลาเริ่มคาบ"
      />
      <TextField
        v-model="reason"
        label="เหตุผล"
        multiline
        required
        :maxlength="500"
        placeholder="เช่น กล้องจับใบหน้าไม่ได้ / นักศึกษาไม่ได้ให้ความยินยอม"
      />
      <p v-if="error" role="alert" class="text-sm text-danger">{{ error }}</p>
    </form>
    <template #actions>
      <BaseButton variant="secondary" @click="open = false">ยกเลิก</BaseButton>
      <BaseButton type="submit" form="manual-attendance-form" :loading="saving">บันทึก</BaseButton>
    </template>
  </BaseDialog>
</template>
