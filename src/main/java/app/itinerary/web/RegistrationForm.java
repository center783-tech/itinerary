package app.itinerary.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class RegistrationForm {

    @NotBlank(message = "請輸入名稱")
    @Size(max = 100, message = "名稱最多 100 字")
    private String displayName;

    @NotBlank(message = "請輸入 Email")
    @Email(message = "Email 格式不正確")
    private String email;

    @NotBlank(message = "請輸入密碼")
    @Size(min = 8, max = 72, message = "密碼需 8 到 72 個字元")
    private String password;

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}
