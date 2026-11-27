# AI Provider Compatibility

**Last Updated**: 2026-11-27

This document describes which AI providers AppForge supports, their requirements, and known limitations.

## Supported Providers

### Sign in with ChatGPT ✅ (Primary)

**Status**: Planned - Build First  
**Supported Plans**: ChatGPT Go, Plus, Pro, Business  
**Free Plan**: ❌ NOT SUPPORTED

OpenAI's official "Sign in with ChatGPT" documentation explicitly lists eligible plans as:
> "Eligible ChatGPT Go, Plus, Pro, and Business subscribers can choose to use their ChatGPT plan for AI requests."

**Free ChatGPT accounts are not eligible** for the plan usage feature. If a user signs in with a Free account:
1. AppForge will detect the plan limitation from the API response
2. Display a clear message: "Your ChatGPT Free plan doesn't include third-party app access. Try OpenRouter's free models instead."
3. Offer a one-tap switch to OpenRouter sign-in

**How it works**:
- OAuth PKCE flow via system browser (Custom Tabs)
- No API key required
- Usage counts against user's ChatGPT plan limits
- User can manage AppForge's access in ChatGPT Settings → Usage

**Requirements**:
- ChatGPT Go, Plus, Pro, or Business subscription
- Approve AppForge in the ChatGPT authorization screen

**Limitations**:
- Mobile OAuth flow unconfirmed by OpenAI (desktop documented)
- No temperature or max_tokens control
- History must be sent in each request (no server-side context)

---

### OpenRouter ✅ (Secondary/Fallback)

**Status**: Planned - Build Second  
**Cost**: Free tier available (~50 requests/day)

**How it works**:
- OAuth PKCE issues an API key tied to user's OpenRouter account
- AppForge never sees the user's password
- Free models available without payment

**Free Tier Limits**:
- 20 requests per minute
- 50 requests per day (1,000/day after buying 10 credits)
- Access to models marked `:free`

**Requirements**:
- OpenRouter account (free to create)

**Best for**:
- Users without ChatGPT subscriptions
- Fallback when ChatGPT plan is exhausted
- Testing and small projects

---

### User API Keys ✅ (Advanced)

**Status**: Planned - Optional Fallback  
**Location**: Settings → Advanced → API Keys

For power users who prefer their own API keys:

| Provider | Supported | Notes |
|----------|-----------|-------|
| OpenAI API | ✅ | Direct API billing |
| Anthropic API | ✅ | Direct API billing |
| OpenRouter API | ✅ | Bring your own key |
| Google AI Studio | ⚠️ | See restrictions below |

**Google AI Studio Restrictions**:
- Hidden for users in UK, EEA, and Switzerland
- Google's terms require "Paid Services" for these regions
- Terms state "not for consumer use"
- If shown, marked as "Experimental" with warning

---

### On-Device Models 🧪 (Experimental)

**Status**: Future - Offline Fallback

| Model | License | Notes |
|-------|---------|-------|
| Gemma 4 | Apache-2.0 | Via LiteRT-LM, any capable phone |
| Gemini Nano | ML Kit Terms | Supported devices only |

**Best for**:
- Explaining build errors
- Simple code edits
- Offline use
- Privacy-conscious users

**Limitations**:
- Too weak for full app generation
- Not suitable as primary provider

---

## Unsupported Providers ❌

The following are **explicitly unsupported** due to terms of service violations:

### Claude Subscription Login ❌

**Reason**: Anthropic explicitly prohibits third-party apps from using Claude.ai credentials.

> "Anthropic does not permit third-party developers to offer Claude.ai login into their own applications, or to route requests through Free, Pro, Max, or Ultra plan credentials on behalf of their users."

**Alternative**: Use OpenRouter (which offers Claude models) or enter an Anthropic API key.

### Gemini CLI / Google Consumer Login ❌

**Reason**: Google explicitly prohibits third-party access.

> "Directly accessing the services powering Gemini CLI using third-party software, tools, or services is a violation of applicable terms and policies. Such actions may be grounds for suspension or termination of your account."

**Alternative**: Use Google AI Studio API key (with restrictions noted above).

### Cursor Login / Private Endpoints ❌

**Reason**: Cursor staff have stated this violates ToS.

> "Using your subscription outside official clients can trigger abuse enforcement, up to and including an account ban."

**Alternative**: None currently. Cursor Cloud Agents API may be supported later with explicit permission.

### Termux CLI Bridges ❌

**Reason**: Bridging to CLIs (Gemini CLI, Claude Code, etc.) that use consumer credentials violates those services' terms.

---

## Plan Detection and Fallback Flow

```
User taps "Sign in with ChatGPT"
    ↓
OAuth flow completes
    ↓
Check granted scopes / plan info
    ↓
┌─────────────────────────────────────┐
│ Plan = Go/Plus/Pro/Business?        │
├──────────────┬──────────────────────┤
│     Yes      │         No           │
│      ↓       │          ↓           │
│  Continue    │  Show message:       │
│  with        │  "Free plan not      │
│  ChatGPT     │  supported. Try      │
│              │  OpenRouter?"        │
│              │          ↓           │
│              │  [Try OpenRouter]    │
└──────────────┴──────────────────────┘
```

---

## Privacy Notice

When using any AI provider, AppForge sends the following data:

- Your prompts describing what you want to build
- Project source code (when asking for modifications)
- Build error messages (when asking for fixes)

**Data is NOT sent to**:
- AppForge servers (there are none)
- Any provider other than the one you selected

**You control**:
- Which provider to use
- When to send data (explicit "Generate" action)
- Signing out removes stored tokens

---

## Age Restrictions

Per provider terms:

| Provider | Minimum Age |
|----------|-------------|
| OpenAI (ChatGPT) | 13+ (18+ in some regions) |
| OpenRouter | 18+ |
| Google AI Studio | 18+ |
| Anthropic API | 18+ |

AppForge displays an age confirmation during onboarding.

---

## Regional Restrictions

| Region | Restrictions |
|--------|--------------|
| UK | Google AI Studio free tier hidden |
| EEA | Google AI Studio free tier hidden |
| Switzerland | Google AI Studio free tier hidden |
| Other | No restrictions |

These restrictions are based on Google's Gemini API Terms requiring "Paid Services" for UK/EEA/Swiss users.

---

## Sources

- [OpenAI: Sign in with ChatGPT](https://developers.openai.com/siwc/token-sharing-open-source)
- [OpenAI: Eligible plans](https://learn.chatgpt.com/docs/sign-in-with-chatgpt)
- [OpenRouter: OAuth PKCE](https://openrouter.ai/docs/guides/overview/auth/oauth)
- [Anthropic: Legal and Compliance](https://code.claude.com/docs/en/legal-and-compliance)
- [Google: Gemini API Terms](https://ai.google.dev/gemini-api/terms)
- [Google: Gemini CLI Terms](https://geminicli.com/docs/resources/tos-privacy/)
