<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { CircleCheck, MagicStick } from '@element-plus/icons-vue'
import {
  createCronJob,
  updateCronJob,
  previewCronExpr,
  listMisfirePolicies,
  type CronJobInfo,
  type CronPreview,
} from '@/api/cronJob'
import type { EnumOption } from '@/api/common'

/**
 * 定时任务新增 / 修改弹框。
 * <p>
 * CRON 表达式输入时防抖调用后端预览接口，实时展示合法性 + 未来 5 次触发时间；
 * 预览只是辅助提示，最终以保存时后端校验为准。
 */
const props = defineProps<{
  /** edit 时为要修改的任务；create 时为 undefined */
  job?: CronJobInfo
}>()

const emit = defineEmits<{
  (e: 'saved'): void
}>()

const visible = defineModel<boolean>({ default: false })

const submitting = ref(false)
const formRef = ref<FormInstance>()
const mode = computed<'create' | 'edit'>(() => (props.job ? 'edit' : 'create'))

const misfireOptions = ref<EnumOption[]>([])

const form = reactive({
  id: undefined as number | undefined,
  name: '',
  beanName: '',
  methodName: '',
  methodParams: '',
  cronExpr: '',
  misfirePolicy: 'fire_now',
  concurrent: 0,
  enabled: 1,
})

const rules: FormRules = {
  name: [
    { required: true, message: '请输入任务名称', trigger: 'blur' },
    { max: 100, message: '长度不能超过 100 个字符', trigger: 'blur' },
  ],
  beanName: [
    { required: true, message: '请输入 Spring Bean 名称', trigger: 'blur' },
    { max: 200, message: '长度不能超过 200 个字符', trigger: 'blur' },
  ],
  methodName: [
    { required: true, message: '请输入方法名称', trigger: 'blur' },
    { max: 100, message: '长度不能超过 100 个字符', trigger: 'blur' },
  ],
  methodParams: [
    {
      validator: (_rule: unknown, value: string, callback: (err?: Error) => void) => {
        const v = (value ?? '').trim()
        if (!v) {
          callback()
          return
        }
        try {
          const parsed: unknown = JSON.parse(v)
          if (!Array.isArray(parsed)) {
            callback(new Error('必须是 JSON 数组，如 ["daily", 500, true]'))
            return
          }
          callback()
        } catch {
          callback(new Error('不是合法的 JSON，如 ["daily", 500, true]'))
        }
      },
      trigger: 'blur',
    },
    { max: 500, message: '长度不能超过 500 个字符', trigger: 'blur' },
  ],
  cronExpr: [
    { required: true, message: '请输入 CRON 表达式', trigger: 'blur' },
    { validator: (_rule: unknown, _value: string, callback: (err?: Error) => void) => {
        if (preview.value && !preview.value.valid) {
          callback(new Error('无效的 CRON 表达式（需为 6 位：秒 分 时 日 月 周）'))
          return
        }
        callback()
      }, trigger: 'blur' },
  ],
  misfirePolicy: [{ required: true, message: '请选择错过执行策略', trigger: 'change' }],
}

function resetForm() {
  form.id = undefined
  form.name = ''
  form.beanName = ''
  form.methodName = ''
  form.methodParams = ''
  form.cronExpr = ''
  form.misfirePolicy = misfireOptions.value[0]?.code ?? 'fire_now'
  form.concurrent = 0
  form.enabled = 1
}

// ==================== CRON 预览（防抖） ====================

const preview = ref<CronPreview | null>(null)
const previewing = ref(false)
let previewTimer: ReturnType<typeof setTimeout> | undefined
let previewSeq = 0

async function doPreview(expr: string) {
  if (!expr.trim()) {
    preview.value = null
    return
  }
  const seq = ++previewSeq
  previewing.value = true
  try {
    const res = await previewCronExpr(expr.trim())
    // 丢弃过期响应，避免快速输入时旧结果覆盖新结果
    if (seq === previewSeq) preview.value = res
  } catch {
    if (seq === previewSeq) preview.value = null
  } finally {
    if (seq === previewSeq) previewing.value = false
  }
}

watch(
  () => form.cronExpr,
  (expr) => {
    if (previewTimer) clearTimeout(previewTimer)
    previewTimer = setTimeout(() => doPreview(expr), 300)
  },
)

// ==================== 常用表达式快捷填充 ====================

/** 常用 CRON 模板：按"每 N 秒 / 分钟 / 小时 / 每天几点 / 工作日几点"组织 */
const CRON_PRESETS: { label: string; value: string }[] = [
  { label: '每 10 秒', value: '*/10 * * * * ?' },
  { label: '每分钟', value: '0 * * * * ?' },
  { label: '每 5 分钟', value: '0 */5 * * * ?' },
  { label: '每小时', value: '0 0 * * * ?' },
  { label: '每天 03:00', value: '0 0 3 * * ?' },
  { label: '工作日 09:00', value: '0 0 9 * * MON-FRI' },
]

function applyPreset(value: string) {
  form.cronExpr = value
}

// ==================== 打开 / 提交 ====================

watch(visible, async (open) => {
  if (!open) return
  if (misfireOptions.value.length === 0) {
    try {
      misfireOptions.value = (await listMisfirePolicies()) ?? []
    } catch (e) {
      ElMessage.error((e as Error)?.message || '错过执行策略获取失败')
    }
  }
  resetForm()
  if (props.job) {
    form.id = props.job.id
    form.name = props.job.name
    form.beanName = props.job.beanName
    form.methodName = props.job.methodName
    form.methodParams = props.job.methodParams ?? ''
    form.cronExpr = props.job.cronExpr
    form.misfirePolicy = props.job.misfirePolicy
    form.concurrent = props.job.concurrent
    form.enabled = props.job.enabled
  }
  preview.value = null
  formRef.value?.clearValidate()
})

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const methodParams = form.methodParams.trim()
    const payload = {
      name: form.name.trim(),
      beanName: form.beanName.trim(),
      methodName: form.methodName.trim(),
      methodParams: methodParams ? JSON.stringify(JSON.parse(methodParams)) : undefined,
      cronExpr: form.cronExpr.trim(),
      misfirePolicy: form.misfirePolicy,
      concurrent: form.concurrent,
    }
    if (mode.value === 'create') {
      await createCronJob({ ...payload, enabled: form.enabled })
      ElMessage.success('新增成功')
    } else {
      await updateCronJob({ id: form.id!, ...payload })
      ElMessage.success('修改成功，下次触发时间已重新计算')
    }
    visible.value = false
    emit('saved')
  } catch (e) {
    ElMessage.error((e as Error)?.message || '保存失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="mode === 'create' ? '新增定时任务' : '修改定时任务'"
    width="640px"
    destroy-on-close
    :close-on-click-modal="false"
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="120px">
      <el-form-item label="任务名称" prop="name">
        <el-input v-model="form.name" maxlength="100" placeholder="如：流水线状态兜底同步" />
      </el-form-item>

      <el-divider content-position="left">调用目标</el-divider>
      <el-form-item label="Bean 名称" prop="beanName">
        <el-input v-model="form.beanName" maxlength="200" placeholder="Spring 容器中的 Bean 名称，如 platformCronJobSample" />
      </el-form-item>
      <el-form-item label="方法名称" prop="methodName">
        <el-input v-model="form.methodName" maxlength="100" placeholder="如 heartbeat / echo / sleep" />
      </el-form-item>
      <el-form-item label="方法参数" prop="methodParams">
        <el-input
          v-model="form.methodParams"
          maxlength="500"
          placeholder='JSON 数组，如 ["daily", 500, true]；无参留空'
        />
        <div class="form-tip">
          按目标方法参数顺序传入，支持 String / Integer / Long / Double / Boolean
        </div>
      </el-form-item>

      <el-divider content-position="left">调度规则</el-divider>
      <el-form-item label="CRON 表达式" prop="cronExpr">
        <el-input
          v-model="form.cronExpr"
          maxlength="128"
          placeholder="6 位：秒 分 时 日 月 周，如 0 0 3 * * ?"
          class="cron-input"
        >
          <template #append>
            <el-dropdown trigger="click" @command="applyPreset">
              <el-button :icon="MagicStick">常用</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item
                    v-for="p in CRON_PRESETS"
                    :key="p.value"
                    :command="p.value"
                    :title="p.value"
                  >
                    {{ p.label }}
                    <span class="preset-cron">{{ p.value }}</span>
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-input>
        <div class="form-tip">6 位格式：秒 分 时 日 月 周（日 与 周 二选一，另一个填 ?）</div>
        <!-- 预览：合法性 + 未来 5 次触发时间 -->
        <div v-loading="previewing" class="cron-preview">
          <template v-if="preview">
            <el-alert
              v-if="!preview.valid"
              type="error"
              :closable="false"
              show-icon
              title="无效的 CRON 表达式"
            />
            <template v-else-if="preview.upcomingFireTimes?.length">
              <div class="preview-title">
                <el-icon class="ok-icon"><CircleCheck /></el-icon>
                表达式合法，未来触发时间：
              </div>
              <div class="preview-list">
                <span v-for="t in preview.upcomingFireTimes" :key="t" class="preview-item">{{ t }}</span>
              </div>
            </template>
            <div v-else class="form-tip">表达式合法，但从现在起 1 年内没有触发时间</div>
          </template>
        </div>
      </el-form-item>
      <el-form-item label="错过执行策略" prop="misfirePolicy">
        <el-select v-model="form.misfirePolicy" style="width: 100%">
          <el-option
            v-for="m in misfireOptions"
            :key="m.code"
            :label="`${m.description}（${m.code}）`"
            :value="m.code"
          />
        </el-select>
        <div class="form-tip">
          所有实例重启等原因错过触发时间后的处理：立即补跑一次 / 仅补偿一次 / 直接跳过
        </div>
      </el-form-item>
      <el-form-item label="允许并发">
        <el-switch v-model="form.concurrent" :active-value="1" :inactive-value="0" />
        <span class="form-tip inline-tip">
          {{ form.concurrent === 1 ? '允许：上一次未结束也可再次触发' : '禁止（默认）：同一时间只跑一个实例，跨实例由 Redisson 锁兜底' }}
        </span>
      </el-form-item>
      <el-form-item v-if="mode === 'create'" label="创建后启用">
        <el-switch v-model="form.enabled" :active-value="1" :inactive-value="0" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-tip {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.4;
  width: 100%;
}
.inline-tip {
  margin-left: 8px;
}
.cron-preview {
  width: 100%;
  margin-top: 6px;
  min-height: 8px;
}
.preview-title {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--el-color-success);
}
.ok-icon {
  color: var(--el-color-success);
}
.preview-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 4px;
}
.preview-item {
  font-size: 12px;
  padding: 1px 8px;
  border-radius: 10px;
  background: var(--el-color-success-light-9);
  color: var(--el-color-success);
  font-variant-numeric: tabular-nums;
}
.preset-cron {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
