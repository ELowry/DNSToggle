package com.ericlowry.dnstoggle.util

/**
 * Pure Kotlin utility object for parsing dumpsys vpn_management and dumpsys connectivity output,
 * pm command output, and matching IP tunnel address filters.
 */
object VpnDumpParser {
	private val userHeaderRegex =
		Regex("""(?:VPN for user|User|mUserId)\s*[=:]?\s*(\d+)""", RegexOption.IGNORE_CASE)
	private val userColonPackageRegex =
		Regex("""^\s*(\d+)\s*:\s*(\S+)""")
	private val activePackageRegex =
		Regex(
			"""\b(?:Active package name|mPackage|Package|ownerPackage)\s*[=:]\s*(\S+)""",
			RegexOption.IGNORE_CASE
		)
	private val extraPackageRegex =
		Regex("""extra:\s*(?:VPN:)?([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)""")
	private val ownerUidRegex =
		Regex("""(?:ownerUid|OwnerUid|mOwnerUid)\s*[=:]\s*(\d+)""")
	private val adminUidsRegex =
		Regex("""(?:adminUids|AdminUids|administratorUids)\s*[=:]\s*\[\s*(\d+)""")
	private val packageNamePattern =
		Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$""")
	private val pmOutputRegex =
		Regex("""package:([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)""")
	private val connectedStateRegex =
		Regex("""\bCONNECTED\b""")

	/**
	 * Parses active VPN package name from dumpsys vpn_management or dumpsys connectivity output.
	 *
	 * @param vpnManagementDump Raw text output of `dumpsys vpn_management`
	 * @param connectivityDump Raw text output of `dumpsys connectivity`
	 * @param currentUserId Target Android user ID (e.g. 0)
	 * @param uidResolver Callback resolving a Linux UID to package name if dumpsys provides UID
	 * @return The active VPN package name or null if none detected
	 */
	fun parseActiveVpnPackage(
		vpnManagementDump: String?,
		connectivityDump: String?,
		currentUserId: Int,
		uidResolver: (Int) -> String?
	): String? {
		if (!vpnManagementDump.isNullOrBlank()) {
			var sectionUserId = currentUserId
			val lines = vpnManagementDump.lines()
			for (line in lines) {
				val userColonMatch = userColonPackageRegex.find(line)
				if (userColonMatch != null) {
					val lineUserId = userColonMatch.groupValues[1].toIntOrNull()
					if (lineUserId != null) {
						sectionUserId = lineUserId
					}
					val token = userColonMatch.groupValues[2].trimEnd(',', ';', ']', '}')
					if (lineUserId == currentUserId && isValidPackageName(token)) {
						return token
					}
				}
				val userMatch = userHeaderRegex.find(line)
				if (userMatch != null) {
					sectionUserId = userMatch.groupValues[1].toIntOrNull() ?: currentUserId
				}
				val pkgMatch = activePackageRegex.find(line)
				if (pkgMatch != null) {
					val token = pkgMatch.groupValues[1].trimEnd(',', ';', ']', '}')
					if (sectionUserId == currentUserId && isValidPackageName(token)) {
						return token
					}
				}
			}
		}

		if (!connectivityDump.isNullOrBlank()) {
			val lines = connectivityDump.lines()
			var inVpnBlock = false
			var currentBlockExtraPkg: String? = null
			var currentBlockUid: Int? = null
			var inCandidateAgentBlock = false
			var candidateIsConnected = false
			var candidateHasVpn = false
			var candidateHasNotVpn = false

			fun processCurrentBlock(): String? {
				if (!inVpnBlock) {
					return null
				}
				val blockUid = currentBlockUid
				val extraPkg = currentBlockExtraPkg
				if (extraPkg != null && isValidPackageName(extraPkg)) {
					if ((blockUid != null && (blockUid / 100000) == currentUserId) || (blockUid == null && currentUserId == 0)) {
						return extraPkg
					}
				}
				if (blockUid != null && blockUid > 0 && (blockUid / 100000) == currentUserId) {
					val resolved = uidResolver(blockUid)
					if (isValidPackageName(resolved)) {
						return resolved
					}
				}
				return null
			}

			for (line in lines) {
				val trimmed = line.trim()
				val isNetworkAgentLine =
					trimmed.startsWith("NetworkAgentInfo[") || trimmed.startsWith("NetworkAgentInfo")
				if (isNetworkAgentLine || trimmed.isEmpty()) {
					if (inCandidateAgentBlock && candidateHasVpn && candidateIsConnected && !candidateHasNotVpn) {
						inVpnBlock = true
					}
					val result = processCurrentBlock()
					if (result != null) {
						return result
					}
					inVpnBlock = false
					inCandidateAgentBlock = isNetworkAgentLine
					candidateIsConnected = false
					candidateHasVpn = false
					candidateHasNotVpn = false
					currentBlockExtraPkg = null
					currentBlockUid = null
				}

				if (inCandidateAgentBlock) {
					if (line.contains("type: VPN[") ||
						line.contains("TRANSPORT_VPN") ||
						line.contains("ni{VPN ") ||
						line.contains("ni{VPN[") ||
						line.contains("Transports: VPN")
					) {
						candidateHasVpn = true
					}
					if (connectedStateRegex.containsMatchIn(line)) {
						candidateIsConnected = true
					}
					if (line.contains("NOT_VPN") && !line.contains("TRANSPORT_VPN")) {
						candidateHasNotVpn = true
					}

					val extraMatch = extraPackageRegex.find(line)
					if (extraMatch != null) {
						currentBlockExtraPkg = extraMatch.groupValues[1]
					}
					val uidMatch = ownerUidRegex.find(line)
					if (uidMatch != null) {
						currentBlockUid = uidMatch.groupValues[1].toIntOrNull()
					} else if (currentBlockUid == null) {
						val adminMatch = adminUidsRegex.find(line)
						if (adminMatch != null) {
							currentBlockUid = adminMatch.groupValues[1].toIntOrNull()
						}
					}
				}
			}
			if (inCandidateAgentBlock && candidateHasVpn && candidateIsConnected && !candidateHasNotVpn) {
				inVpnBlock = true
			}
			val result = processCurrentBlock()
			if (result != null) {
				return result
			}
		}

		return null
	}

	/**
	 * Parses output from `pm list packages --uid <uid>`.
	 *
	 * @param pmOutput Command output from pm
	 * @return Parsed package name or null
	 */
	fun parsePackageFromPmOutput(pmOutput: String?): String? {
		if (pmOutput.isNullOrBlank()) {
			return null
		}
		for (line in pmOutput.lines()) {
			val match = pmOutputRegex.find(line)
			if (match != null) {
				val pkg = match.groupValues[1]
				if (isValidPackageName(pkg)) {
					return pkg
				}
			}
		}
		return null
	}

	/**
	 * Checks if given tunnel or DNS addresses match an address filter specification.
	 *
	 * @param tunnelAddresses IP address strings reported on the VPN interface
	 * @param dnsAddresses DNS server IP addresses configured on the VPN
	 * @param filter Optional comma-separated IP/subnet filter tokens
	 * @return True if filter is null/blank or all tokens match at least one IP address
	 */
	fun matchesAddressFilter(
		tunnelAddresses: List<String>,
		dnsAddresses: List<String>,
		filter: String?
	): Boolean {
		if (filter.isNullOrBlank()) {
			return true
		}
		val tokens = filter.split(",").map { it.trim() }.filter { it.isNotEmpty() }
		if (tokens.isEmpty()) {
			return true
		}

		val allTargetAddresses = (tunnelAddresses + dnsAddresses).map { it.trim() }

		for (token in tokens) {
			val tokenMatched = allTargetAddresses.any { address ->
				isAddressMatch(address, token)
			}
			if (!tokenMatched) {
				return false
			}
		}
		return true
	}

	/**
	 * Validates whether a filter string is null/blank or a comma-separated list of valid IPv4/IPv6
	 * addresses or CIDR subnets. Never performs DNS resolution.
	 *
	 * @param filter Optional comma-separated IP or CIDR filter string
	 * @return True if valid or blank, false otherwise
	 */
	fun isValidAddressFilter(filter: String?): Boolean {
		if (filter.isNullOrBlank()) {
			return true
		}
		val rawParts = filter.split(",")
		val tokens = rawParts.map { it.trim() }
		if (tokens.any { it.isEmpty() }) {
			return false
		}
		for (token in tokens) {
			if (token.contains("/")) {
				val cidrParts = token.split("/")
				if (cidrParts.size != 2) {
					return false
				}
				val ipBytes = parseIpToBytes(cidrParts[0].trim()) ?: return false
				val prefixLen = cidrParts[1].trim().toIntOrNull() ?: return false
				val maxBits = ipBytes.size * 8
				if (prefixLen !in 0..maxBits) {
					return false
				}
			} else {
				if (parseIpToBytes(token) == null) {
					return false
				}
			}
		}
		return true
	}

	/**
	 * Validates whether a token string is a valid Android package name.
	 *
	 * @param token Potential package name string
	 * @return True if token represents a valid package name
	 */
	fun isValidPackageName(token: String?): Boolean {
		if (token.isNullOrBlank()) {
			return false
		}
		if (token == "null" || token.startsWith("[Legacy")) {
			return false
		}
		return packageNamePattern.matches(token)
	}

	private fun sanitizeIpLiteral(raw: String): String {
		return raw.substringBefore("/").substringBefore("%").trim()
	}

	private fun isAddressMatch(targetAddress: String, filterToken: String): Boolean {
		val cleanTarget = sanitizeIpLiteral(targetAddress)
		val trimmedToken = filterToken.trim()
		if (cleanTarget.isEmpty() || trimmedToken.isEmpty()) {
			return false
		}

		if (trimmedToken.contains("/")) {
			val cidrParts = trimmedToken.split("/")
			if (cidrParts.size != 2) {
				return false
			}
			val prefixLen = cidrParts[1].trim().toIntOrNull() ?: return false
			val baseIp = sanitizeIpLiteral(cidrParts[0])
			return isIpInCidr(cleanTarget, baseIp, prefixLen)
		}

		val targetBytes = parseIpToBytes(cleanTarget)
		val tokenBytes = parseIpToBytes(sanitizeIpLiteral(trimmedToken))
		return targetBytes != null && tokenBytes != null && targetBytes.contentEquals(tokenBytes)
	}

	private fun isIpInCidr(ipStr: String, cidrIpStr: String, prefixLength: Int): Boolean {
		val ipBytes = parseIpToBytes(ipStr) ?: return false
		val cidrBytes = parseIpToBytes(cidrIpStr) ?: return false
		if (ipBytes.size != cidrBytes.size) {
			return false
		}
		val maxBits = ipBytes.size * 8
		if (prefixLength !in 0..maxBits) {
			return false
		}

		var bitsLeft = prefixLength
		for (i in ipBytes.indices) {
			if (bitsLeft >= 8) {
				if (ipBytes[i] != cidrBytes[i]) {
					return false
				}
				bitsLeft -= 8
			} else if (bitsLeft > 0) {
				val mask = (0xFF shl (8 - bitsLeft)) and 0xFF
				if ((ipBytes[i].toInt() and mask) != (cidrBytes[i].toInt() and mask)) {
					return false
				}
				bitsLeft = 0
			} else {
				break
			}
		}
		return true
	}

	private fun parseIpToBytes(ipStr: String): ByteArray? {
		return if (ipStr.contains(':')) {
			parseIpv6ToBytes(ipStr)
		} else {
			parseIpv4ToBytes(ipStr)
		}
	}

	private fun parseIpv4ToBytes(ipStr: String): ByteArray? {
		val parts = ipStr.split(".")
		if (parts.size != 4) {
			return null
		}
		val bytes = ByteArray(4)
		for (i in 0 until 4) {
			if (parts[i].isEmpty()) {
				return null
			}
			val valInt = parts[i].toIntOrNull() ?: return null
			if (valInt !in 0..255) {
				return null
			}
			bytes[i] = valInt.toByte()
		}
		return bytes
	}

	private fun parseIpv6ToBytes(ipStr: String): ByteArray? {
		if (ipStr.isEmpty() || ipStr.contains(":::")) {
			return null
		}
		val doubleColonParts = ipStr.split("::")
		if (doubleColonParts.size > 2) {
			return null
		}

		fun expandSide(side: String): List<Int>? {
			if (side.isEmpty()) {
				return emptyList()
			}
			if (side.startsWith(":") || side.endsWith(":")) {
				return null
			}
			val rawGroups = side.split(":")
			val result = mutableListOf<Int>()
			for (index in rawGroups.indices) {
				val group = rawGroups[index]
				if (index == rawGroups.lastIndex && group.contains('.')) {
					val ipv4 = parseIpv4ToBytes(group) ?: return null
					val high = ((ipv4[0].toInt() and 0xFF) shl 8) or (ipv4[1].toInt() and 0xFF)
					val low = ((ipv4[2].toInt() and 0xFF) shl 8) or (ipv4[3].toInt() and 0xFF)
					result.add(high)
					result.add(low)
				} else {
					if (group.length !in 1..4) {
						return null
					}
					val isHex = group.all { ch ->
						ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
					}
					if (!isHex) {
						return null
					}
					val parsed = group.toIntOrNull(16) ?: return null
					result.add(parsed)
				}
			}
			return result
		}

		val hextets: List<Int> = if (doubleColonParts.size == 2) {
			val left = expandSide(doubleColonParts[0]) ?: return null
			val right = expandSide(doubleColonParts[1]) ?: return null
			if (left.size + right.size >= 8) {
				return null
			}
			val zeroCount = 8 - left.size - right.size
			left + List(zeroCount) { 0 } + right
		} else {
			val all = expandSide(doubleColonParts[0]) ?: return null
			if (all.size != 8) {
				return null
			}
			all
		}

		val bytes = ByteArray(16)
		for (i in 0 until 8) {
			val value = hextets[i]
			bytes[i * 2] = ((value shr 8) and 0xFF).toByte()
			bytes[i * 2 + 1] = (value and 0xFF).toByte()
		}
		return bytes
	}
}
