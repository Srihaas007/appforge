# Privacy Policy

**DRAFT - REQUIRES LEGAL REVIEW BEFORE PUBLICATION**

*Last updated: [Date]*

This Privacy Policy explains how AppForge handles your personal data in compliance with the UK General Data Protection Regulation (UK GDPR) and the Data Protection Act 2018.

---

## 1. Data Controller

**Controller:** [Controller name]  
**Email:** [Contact email]  
**Address:** [Address - placeholder]

---

## 2. About AppForge

AppForge is a free Android application, licensed under the Business Source License 1.1, that enables users to create Android apps through natural language prompts with AI assistance. Personal, educational, research and evaluation use is permitted; commercial use requires a paid license. Apps you generate with AppForge belong to you and are not covered by that license.

**Important:** AppForge does not operate any backend servers. All data processing occurs on your device or through third-party AI providers you choose to connect.

---

## 3. Data We Process

### 3.1 Data Stored Locally on Your Device

| Data Type | Purpose | Storage Location | Retention |
|-----------|---------|------------------|-----------|
| App project files and source code | To build Android applications | Device internal storage | Until you delete the project |
| Project metadata (names, timestamps) | To manage and display your projects | Device internal storage | Until you delete the project |
| Local profile (optional) | To personalise your experience | Device internal storage | Until you remove it |
| App preferences and settings | To remember your choices | SharedPreferences | Until you clear app data |
| Build outputs (APK files) | To install generated apps | Device internal storage | Until you delete them |

### 3.2 Data Sent to Third-Party AI Providers

When you use an AI provider (ChatGPT, OpenRouter, etc.), the following data is sent to that provider:

| Data Type | Purpose | Recipient |
|-----------|---------|-----------|
| Your prompts/messages | To generate code and responses | Your chosen AI provider |
| Project context (file contents, errors) | To help the AI understand and fix code | Your chosen AI provider |
| Conversation history (within session) | To maintain context during development | Your chosen AI provider |

**This data is processed under the AI provider's privacy policy, not ours.** See:
- OpenAI: https://openai.com/policies/privacy-policy
- OpenRouter: https://openrouter.ai/privacy

### 3.3 Authentication Credentials

| Data Type | Purpose | Storage Method |
|-----------|---------|----------------|
| AI provider OAuth tokens | To authenticate with your AI provider | Encrypted via Android Keystore |
| Optional API keys | To authenticate with AI providers | Encrypted via Android Keystore |

Credentials are stored using Android's EncryptedSharedPreferences with AES-256-GCM encryption backed by the Android Keystore. They never leave your device except when authenticating with your chosen AI provider.

---

## 4. Data We Do NOT Collect

AppForge does **NOT**:
- ❌ Collect analytics or usage data
- ❌ Track your location
- ❌ Access your contacts, photos, or other personal files
- ❌ Send data to AppForge servers (we have none)
- ❌ Create user accounts on our systems
- ❌ Share data with advertisers
- ❌ Use cookies or tracking technologies

If analytics are ever added in a future version, this will be clearly disclosed, require your consent, and this policy will be updated.

---

## 5. Legal Basis for Processing

Under UK GDPR Article 6, we process your data based on:

| Processing Activity | Legal Basis |
|---------------------|-------------|
| Storing project files | Contract performance (providing the service you requested) |
| Storing preferences | Legitimate interest (improving user experience) |
| Storing credentials | Contract performance (enabling AI provider access you requested) |
| Sending data to AI providers | Your explicit consent (when you sign in and send prompts) |

---

## 6. Your Rights Under UK GDPR

You have the following rights regarding your personal data:

### 6.1 Right of Access (Article 15)
You can access all your data directly on your device. No request needed—it's already in your control.

### 6.2 Right to Rectification (Article 16)
You can edit your profile and project data directly in the app.

### 6.3 Right to Erasure (Article 17)
You can delete your data by:
- Deleting individual projects in the app
- Signing out of AI providers (removes tokens)
- Clearing app data in Android Settings
- Uninstalling AppForge (removes all local data)

### 6.4 Right to Data Portability (Article 20)
Your project files are stored as standard files on your device. You can copy them using any file manager.

### 6.5 Right to Withdraw Consent (Article 7)
You can withdraw consent for AI provider access by signing out at any time. This does not affect data already sent to that provider.

### 6.6 Right to Object (Article 21)
Since we process minimal data with legitimate interests, you can object by not using the relevant features.

### 6.7 Right to Lodge a Complaint
You have the right to lodge a complaint with:

**Information Commissioner's Office (ICO)**  
Wycliffe House, Water Lane  
Wilmslow, Cheshire SK9 5AF  
https://ico.org.uk/make-a-complaint/

---

## 7. Data Security

We implement appropriate security measures:

| Measure | Implementation |
|---------|----------------|
| Credential encryption | AES-256-GCM via Android Keystore |
| Secure token storage | EncryptedSharedPreferences |
| Path traversal protection | Canonical path validation |
| Project isolation | Sandboxed project directories |
| Sensitive file protection | Approval required for manifest/gradle changes |

---

## 8. Data Transfers

### 8.1 To AI Providers
When you use an AI provider, your prompts and project context are transferred to that provider's servers. These may be located outside the UK. Each provider is responsible for their own data protection compliance:

- **OpenAI (US):** Relies on Standard Contractual Clauses
- **OpenRouter:** See their privacy policy for transfer mechanisms

### 8.2 No Other Transfers
AppForge does not transfer your data to any other parties.

---

## 9. Children's Privacy

AppForge is not intended for users under 18 years of age. We do not knowingly process data from children. AI providers also require users to be 18+.

---

## 10. Third-Party Services

This app integrates with third-party AI providers. When you use these services, their privacy policies apply:

| Provider | Privacy Policy |
|----------|----------------|
| OpenAI (ChatGPT) | https://openai.com/policies/privacy-policy |
| OpenRouter | https://openrouter.ai/privacy |

---

## 11. Changes to This Policy

We may update this Privacy Policy. Changes will be:
- Noted with an updated "Last updated" date
- Communicated through the app when significant
- Requiring renewed consent where legally necessary

---

## 12. Contact Us

For privacy-related questions or to exercise your rights:

**Data Controller:** [Controller name]  
**Email:** [Contact email]  
**Address:** [Address - placeholder]

We will respond to requests within one month as required by UK GDPR.

---

## 13. Data Protection Officer

[DPO appointment status - if applicable, include details; if not required, state why]

---

**DRAFT DOCUMENT - NOT FOR PRODUCTION USE WITHOUT LEGAL REVIEW**

*This document requires review by qualified legal counsel familiar with UK GDPR and Data Protection Act 2018 before publication. Placeholders marked with [brackets] must be completed with accurate information.*
