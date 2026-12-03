import http from './http'

/** 前端调用的后端接口，路径与 controller 上的 @RequestMapping 对应。 */
export const login = (data) => http.post('/api/auth/login', data)
export const register = (data) => http.post('/api/auth/register', data)
export const me = () => http.get('/api/auth/me')
export const logout = () => http.post('/api/auth/logout')
export const getMyAvatar = () => http.get('/api/auth/avatar', {
  responseType: 'blob',
  validateStatus: (s) => s === 200 || s === 204 || s === 404
})
export const uploadMyAvatar = (file) => {
  const fd = new FormData()
  fd.append('file', file)
  return http.post('/api/auth/avatar', fd)
}

export const listClasses = () => http.get('/api/classes')
export const classOptions = () => http.get('/api/classes/options')
export const registrationClasses = () => http.get('/api/auth/classes')
export const saveClass = (data) => data.id ? http.put(`/api/classes/${data.id}`, data) : http.post('/api/classes', data)

export const dashboard = () => http.get('/api/dashboard')

export const pageUsers = (params) => http.get('/api/users', { params })
export const batchStatusUsers = (ids, status) => http.post('/api/users/batch-status', { ids, status }, { silent: true })
export const saveUser = (data) => data.id ? http.put(`/api/users/${data.id}`, data) : http.post('/api/users', data)

export const pageStudents = (params) => http.get('/api/students', { params })
export const studentOptions = () => http.get('/api/students/options')
export const saveStudent = (data) => data.id ? http.put(`/api/students/${data.id}`, data) : http.post('/api/students', data)
export const removeStudent = (id) => http.delete(`/api/students/${id}`)
export const downloadStudentTemplate = () => http.get('/api/students/import-template', { responseType: 'blob' })
export const importStudents = (file) => {
  const fd = new FormData()
  fd.append('file', file)
  return http.post('/api/students/import', fd)
}

export const knowledgeTree = () => http.get('/api/knowledge-points/tree')
export const saveKnowledge = (data) => data.id ? http.put(`/api/knowledge-points/${data.id}`, data) : http.post('/api/knowledge-points', data)
export const removeKnowledge = (id) => http.delete(`/api/knowledge-points/${id}`)
export const previewKnowledgeDelete=(id)=>http.get(`/api/knowledge-points/${id}/delete-preview`)

export const listCategories = () => http.get('/api/question-categories')
export const saveCategory = (data) => data.id ? http.put(`/api/question-categories/${data.id}`, data) : http.post('/api/question-categories', data)
export const removeCategory = (id) => http.delete(`/api/question-categories/${id}`)

export const pageQuestions = (params) => http.get('/api/questions', { params })
export const getQuestion = (id) => http.get(`/api/questions/${id}`)
export const saveQuestion = (data) => data.id ? http.put(`/api/questions/${data.id}`, data) : http.post('/api/questions', data)
export const removeQuestion = (id) => http.delete(`/api/questions/${id}`)
export const downloadQuestionTemplate = () => http.get('/api/questions/import-template', { responseType: 'blob' })
export const importQuestions = (file, defaultKnowledgePointId) => {
  const fd = new FormData()
  fd.append('file', file)
  if (defaultKnowledgePointId) fd.append('defaultKnowledgePointId', defaultKnowledgePointId)
  return http.post('/api/questions/import', fd)
}
export const exportQuestionsPdf = (payload) => http.post('/api/questions/export-pdf', payload, { responseType: 'blob' })

export const pagePapers = (params) => http.get('/api/papers', { params })
export const paperOptions = () => http.get('/api/papers/options')
export const getPaper = (id) => http.get(`/api/papers/${id}`)
export const savePaper = (data) => data.id ? http.put(`/api/papers/${data.id}`, data) : http.post('/api/papers', data)
export const removePaper = (id) => http.delete(`/api/papers/${id}`)

export const pageExams = (params) => http.get('/api/exams', { params })
export const getExam = (id) => http.get(`/api/exams/${id}`)
export const saveExam = (data) => data.id ? http.put(`/api/exams/${data.id}`, data) : http.post('/api/exams', data)
export const publishExam = (id) => http.post(`/api/exams/${id}/publish`)
export const stopExam = (id) => http.post(`/api/exams/${id}/stop`)
export const unpublishExam = (id) => http.post(`/api/exams/${id}/unpublish`)
export const setExamVisibility = (id, data) => http.put(`/api/exams/${id}/visibility`, data)
export const examMonitor = (id) => http.get(`/api/exams/${id}/monitor`, { silent: true })
export const examEvents = (id, recordId) => http.get(`/api/exams/${id}/events`, { params: { recordId }, silent: true })
export const forceSubmitExam = (id, recordId) => http.post(`/api/exams/${id}/records/${recordId}/force-submit`)
export const examStatistics = (id) => http.get(`/api/exams/${id}/statistics`)

export const markingList = (params) => http.get('/api/marking/records', { params })
export const markingDetail = (id) => http.get(`/api/marking/records/${id}`)
export const markAnswer = (id, data) => http.post(`/api/marking/answers/${id}`, data)

export const scores = (params) => http.get('/api/scores', { params })
export const classKnowledge = (className) => http.get(`/api/analysis/classes/${encodeURIComponent(className)}/knowledge`)
export const studentKnowledgeAdmin = (studentId) => http.get(`/api/analysis/students/${studentId}/knowledge`)
export const logs = (params) => http.get('/api/logs', { params })

export const myExams = () => http.get('/api/student/exams')
export const startExam = (id) => http.post(`/api/student/exams/${id}/start`)
export const examQuestions = (recordId) => http.get(`/api/student/records/${recordId}/questions`)
export const saveAnswers = (recordId, data) => http.put(`/api/student/records/${recordId}/answers`, data, { silent: true })
export const submitExam = (recordId, data) => http.post(`/api/student/records/${recordId}/submit`, data, { silent: true })
export const reportExamEvent = async (recordId, data) => {
  const body = JSON.stringify(data)
  const abort = new AbortController()
  const timeout = setTimeout(() => abort.abort(), 3000)
  try {
    const response = await fetch(`/api/student/records/${recordId}/events`, {
      method: 'POST', body, signal: abort.signal,
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${localStorage.getItem('token') || ''}` },
      // Large essay answers must use an ordinary request rather than exceed the keepalive quota.
      keepalive: new TextEncoder().encode(body).byteLength <= 60000
    })
    const result = await response.json()
    if (!response.ok || result.code !== 0) throw new Error(result.message || '切屏记录上报失败')
    return result
  } finally { clearTimeout(timeout) }
}
export const examHeartbeat = (recordId) => http.post(`/api/student/records/${recordId}/heartbeat`, null, { silent: true })
export const reviewExam = (recordId) => http.get(`/api/student/records/${recordId}/review`)
export const myKnowledge = () => http.get('/api/student/knowledge-stats')

// Explicit ID selection; destructive errors are shown in a persistent result dialog.
export const batchDeleteUsers = (ids) => http.post('/api/users/batch-delete', { ids }, { silent: true })
export const batchDeleteStudents = (ids) => http.post('/api/students/batch-delete', { ids }, { silent: true })
export const batchDeleteClasses = (ids) => http.post('/api/classes/batch-delete', { ids }, { silent: true })
export const previewBatchDelete = (type, ids) => http.post(`/api/${type}/batch-delete/preview`, { ids }, { silent:true })
export const executeBatchDelete = (type, ids) => http.post(`/api/${type}/batch-delete/execute`, { ids }, { silent:true })
export const batchStatusStudents = (ids, status) => http.post('/api/students/batch-status', { ids, status }, { silent:true })
export const batchTransferStudents = (ids, classId) => http.post('/api/students/batch-transfer', { ids, classId })
export const authPolicy = () => http.get('/api/auth/policy')
export const archiveExam = (id) => http.post(`/api/exams/${id}/archive`)
export const restoreExam = (id) => http.post(`/api/exams/${id}/restore`)

export const previewFixedPaper = (file) => { const fd=new FormData();fd.append('file',file);return http.post('/api/papers/import-preview',fd) }
export const confirmFixedPaper = (data) => http.post('/api/papers/import-confirm',data)
export const paperImportTemplate = (format) => http.get(`/api/papers/import-template/${format}`,{responseType:'blob'})
export const previewRandomPaper = (data) => http.post('/api/papers/random-preview',data)
export const generateRandomPaper = (data) => http.post('/api/papers/random',data)

export const lifecycleReferences=(type,id)=>http.get(`/api/lifecycle/${type}/${id}/references`)
export const lifecycleAction=(type,id,action)=>http.post(`/api/lifecycle/${type}/${id}/${action}`)
export const lifecyclePurge=(type,id,confirmation)=>http.post(`/api/lifecycle/${type}/${id}/purge`,{confirmation})
export const paperPurgePreview=(id)=>http.get(`/api/lifecycle/papers/${id}/purge-preview`)
export const accountLifecycle=(type,id,action,data)=>http.post(`/api/${type}/${id}/${action}`,data)
export const transferTargets=()=>http.get('/api/users/transfer-targets')
export const releaseExamAudience=(id)=>http.post(`/api/exams/${id}/release-audience`)

export const saveCopiedQuestion=(paperId,id,data)=>http.put(`/api/papers/${paperId}/questions/${id}`,data)
export const cleanupPreview=(type,ids)=>http.post(`/api/cleanup/${type}/preview`,{ids},{silent:true})
export const cleanupExecute=(type,data)=>http.post(`/api/cleanup/${type}/execute`,data,{silent:true,timeout:90000})

export const uploadQuestionImage=(file,signal)=>{const data=new FormData();data.append('file',file);return http.post('/api/question-media',data,{signal,silent:true})}
