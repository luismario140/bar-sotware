const path = require('node:path')
const verifyPackage = require('../../installer/verify-packaged-backend.cjs')

module.exports = async ({ appOutDir }) => verifyPackage(path.join(appOutDir, 'resources'))
