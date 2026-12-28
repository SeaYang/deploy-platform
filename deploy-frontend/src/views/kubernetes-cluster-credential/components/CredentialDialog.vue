<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Connection } from '@element-plus/icons-vue'
import {
  testKubernetesConnection,
  saveKubernetesClusterCredential,
  type KubernetesClusterCredentialInfo,
  type KubernetesConnectionTestResult,
} from '@/api/kubernetesClusterCredential'

/**
 * K8s 凭证 新增 / 编辑弹框（设计文档 5.3 / 5.4）
 * - 集群编码只展示不可改：凭证永远跟随集群
 * - Token：新增必填；编辑留空表示沿用已保存的 Token（placeholder 显示脱敏值）
 * - 「测试连接」就地展示结果；修改任意字段后清空上次结果，避免误导
 * - 「保存」：若本次尚未测试成功，先自动调一次测试接口给即时反馈；后端仍会再测一次兜底（K4）
 */
const props = defineProps<{
  /** 列表行；configured=false 为"配置"态，true 为"编辑"态 */
  row: KubernetesClusterCredentialInfo
}>()

const emit = defineEmits<{
  (e: 'saved'): void
}>()

const visible = defineModel<boolean>({ default: false })

const isEdit = computed(() => props.row.configured)
const title = computed(() => (isEdit.value ? '编辑 K8s 凭证' : '配置 K8s 凭证'))

const envLabel = computed(() => (props.row.clusterEnv === 'prod' ? '生产' : '测试'))

// ==================== 表单 ====================
const formRef = ref<FormInstance>()
const submitting = ref(false)

const form = reactive({
  apiServerUrl: '',
  token: '',
  verifySsl: true,
})

const rules: FormRules = {
  apiServerUrl: [
    { required: true, message: '请输入 API Server 地址', trigger: 'blur' },
    {
      pattern: /^https?:\/\//i,
      message: '必须以 http:// 或 https:// 开头',
      trigger: 'blur',
    },
    { max: 500, message: '长度不能超过 500 个字符', trigger: 'blur' },
  ],
  token: [
    {
      validator: (_rule: unknown, value: string, callback: (err?: Error) => void) => {
        // 编辑态允许留空（沿用旧 token）；新增态必填
        if (!isEdit.value && !(value ?? '').trim()) {
          callback(new Error('请输入 Token'))
          return
        }
        callback()
      },
      trigger: 'blur',
    },
  ],
}

// ==================== 测试连接状态（需在 resetForm 之前声明：immediate watch 会在声明阶段同步调用 resetForm） ====================
const testing = ref(false)
const testResult = ref<KubernetesConnectionTestResult | null>(null)

/** 打开时按行数据回显：编辑态回显地址与校验证书，token 留空 */
function resetForm() {
  form.apiServerUrl = props.row.apiServerUrl ?? ''
  form.token = ''
  form.verifySsl = props.row.verifySsl ?? true
  testResult.value = null
  testing.value = false
}

/**
 * visible 变为 true 时回显。必须 immediate：列表页用 v-if="dialogRow" 挂载本组件，
 * 首次点「编辑」时组件在 visible 已经为 true 的状态下被创建，watch 不会触发 false→true，
 * 不加 immediate 会导致第一次打开不回显、第二次才回显。
 */
watch(
  visible,
  (open) => {
    if (open) resetForm()
  },
  { immediate: true },
)

/** 兜底：弹框已打开时切换了目标行（目前列表页每次打开都重新设置 row），也重新回显 */
watch(() => props.row, resetForm)

/** 修改任意字段后清空上次测试结果，避免"改了地址但旁边还显示成功"误导用户 */
watch(
  () => [form.apiServerUrl, form.token, form.verifySsl],
  () => {
    testResult.value = null
  },
)

/** 成功态文案：✓ 连接成功 v1.23.3（326ms） */
const successText = computed(() => {
  if (!testResult.value) return ''
  const r = testResult.value
  return `连接成功${r.serverVersion ? ` ${r.serverVersion}` : ''}（${r.costMs}ms）`
})

/** 失败态文案：第一步通过时附一句"地址可达（版本），但 …"帮助定位是地址还是 token 问题 */
const failureText = computed(() => {
  if (!testResult.value) return ''
  const r = testResult.value
  return r.serverVersion ? `地址可达（${r.serverVersion}），但 ${r.message}` : r.message
})

async function doTest(): Promise<KubernetesConnectionTestResult | null> {
  const res = await testKubernetesConnection({
    clusterCode: props.row.clusterCode,
    apiServerUrl: form.apiServerUrl.trim(),
    // 编辑态留空 → 后端沿用库中旧 token
    token: form.token.trim(),
    verifySsl: form.verifySsl,
  })
  testResult.value = res
  return res
}

async function handleTest() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  testing.value = true
  try {
    const res = await doTest()
    if (res?.success) ElMessage.success('连接成功')
    else ElMessage.error(res?.message ?? '连接失败')
  } catch (e) {
    ElMessage.error((e as Error)?.message || '连接测试请求失败')
  } finally {
    testing.value = false
  }
}

// ==================== 保存 ====================
async function handleSubmit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    // 若本次尚未测试成功，先自动测一次给即时反馈（后端保存时还会再测一次兜底）
    if (!testResult.value?.success) {
      const res = await doTest()
      if (!res?.success) {
        ElMessage.error(res?.message ?? '连接测试失败，已中止保存')
        return
      }
    }
    await saveKubernetesClusterCredential({
      clusterCode: props.row.clusterCode,
      apiServerUrl: form.apiServerUrl.trim(),
      token: form.token.trim(),
      verifySsl: form.verifySsl,
    })
    ElMessage.success('保存成功')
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
  <el-dialog v-model="visible" :title="title" width="600px" destroy-on-close>
    <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
      <el-form-item label="集群编码">
        <el-input :model-value="`${row.clusterCode}（${envLabel}）`" disabled />
      </el-form-item>
      <el-form-item label="API Server" prop="apiServerUrl">
        <el-input
          v-model="form.apiServerUrl"
          maxlength="500"
          placeholder="https://192.168.10.130:6443"
        />
      </el-form-item>
      <el-form-item label="Token" prop="token">
        <el-input
          v-model="form.token"
          type="password"
          show-password
          :placeholder="
            isEdit && row.tokenMasked
              ? `留空表示沿用已保存的 Token（${row.tokenMasked}）`
              : 'ServiceAccount Token，不含 Bearer 前缀'
          "
        />
      </el-form-item>
      <el-form-item label="校验证书">
        <el-switch v-model="form.verifySsl" />
        <span class="form-tip">自签名证书的集群可关闭</span>
      </el-form-item>
      <el-form-item label="连通性">
        <div class="test-area">
          <el-button :icon="Connection" :loading="testing" @click="handleTest">测试连接</el-button>
          <div v-if="testResult" class="test-result">
            <span v-if="testResult.success" class="ok">✓ {{ successText }}</span>
            <span v-else class="fail">✗ {{ failureText }}</span>
          </div>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-tip {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.test-area {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  width: 100%;
}
.test-result {
  font-size: 13px;
  line-height: 1.4;
}
.test-result .ok {
  color: var(--el-color-success);
}
.test-result .fail {
  color: var(--el-color-danger);
}
</style>
