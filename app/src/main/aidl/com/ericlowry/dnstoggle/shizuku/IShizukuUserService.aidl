package com.ericlowry.dnstoggle.shizuku;

interface IShizukuUserService {
	void destroy() = 16777114;
	boolean grantWriteSecureSettings() = 1;
	String getActiveVpnPackage(int userId) = 2;
}
