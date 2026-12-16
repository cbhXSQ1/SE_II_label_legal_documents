// “学生尚未加入班级”是正常业务状态，不是系统加载失败。
// 后端以 AppResult.fail 返回该提示，请求层会 reject 成 Error(message)。
const NOT_IN_CLASS_PATTERN = /尚未加入班级|未加入班级|尚未分班/

export function isNotInClassMessage(value) {
  const message = typeof value === 'string'
    ? value
    : (value?.response?.data?.message || value?.message || '')
  return NOT_IN_CLASS_PATTERN.test(String(message || ''))
}
